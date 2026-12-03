# AIModule 完整架构、接口流程与配置生效指南（初学者入门版）

> 本文档面向 **刚接触本项目或刚入门 Spring Boot / Spring AI 的开发者**，基于 `AIModule` 当前真实源码编写。
> 读完本文，你会清楚三件事：
> 1. **`AIModule` 里每个包、每个核心文件分别是干什么的**；
> 2. **前端发一个请求进来，代码是怎么一步步流转到数据库 / ES / MinIO / 大模型的**；
> 3. **每个 `.yaml` / `.properties` 配置项是如何绑定到 Java 代码并真正生效的**（以及改错了会报什么错）。

---

## 目录

1. [全局鸟瞰：AIModule 做了哪 5 件事？](#1-全局鸟瞰aimodule-做了哪-5-件事)
2. [项目目录速查（包与核心文件地图）](#2-项目目录速查包与核心文件地图)
3. [配置加载与生效全链路（最核心！）](#3-配置加载与生效全链路最核心)
4. [服务启动时自动执行了什么？](#4-服务启动时自动执行了什么)
5. [请求入口、鉴权与统一返回格式](#5-请求入口鉴权与统一返回格式)
6. [子系统一：智能对话与 SSE 流式回复（chat）](#6-子系统一智能对话与-sse-流式回复chat)
7. [子系统二：用户自建模型供应商（chat/provider）](#7-子系统二用户自建模型供应商chatprovider)
8. [子系统三：RAG 知识库（rag）](#8-子系统三rag-知识库rag)
9. [子系统四：AI 生图与 MinIO 回源（imagegen）](#9-子系统四ai-生图与-minio-回源imagegen)
10. [子系统五：AI 工具调用（tool）与 MCP/演示接口（demo）](#10-子系统五ai-工具调用tool与-mcp演示接口demo)
11. [数据库表、异常处理与审计日志](#11-数据库表异常处理与审计日志)
12. [初学者本地启动与高频报错速查](#12-初学者本地启动与高频报错速查)

---

## 1. 全局鸟瞰：AIModule 做了哪 5 件事？

`AIModule` 是一个独立运行的 Spring Boot 微服务（服务名 `AIModuleServer`，默认端口 **`8105`**），它并不是只做 RAG，而是整个系统的 **AI 能力中枢**，包含 5 大业务子系统：

```mermaid
flowchart LR
    Client["前端网页 / 桌宠(dsh-pet)"] --> GW["GatewayModule 网关<br/>校验 JWT -> 注入 X-User-Name"]
    GW --> AI["AIModule (端口 8105)"]

    subgraph AI_SUB["AIModule 五大子系统"]
        CHAT["1. 智能对话 (chat/)<br/>会话管理 / SSE流式 / 思考链 / 桌宠兼容"]
        PROV["2. 用户自建供应商 (chat/provider/)<br/>自定义 BaseURL / 加密 Key / 探活"]
        RAG["3. 知识库 RAG (rag/)<br/>文档入库 / 切片向量化 / 混合检索"]
        IMG["4. AI 生图 (imagegen/)<br/>调用画图模型 / 落 MinIO / 代理取图"]
        TOOL["5. 工具调用 (tool/ & demo/)<br/>查错题 Feign / MCP Client"]
    end

    AI --> CHAT
    AI --> PROV
    AI --> RAG
    AI --> IMG
    AI --> TOOL

    CHAT -->|对话+上下文| LLM["外部大模型 API<br/>(NVIDIA/DeepSeek/用户自建)"]
    CHAT -->|检索资料| RAG
    CHAT -->|Function Calling| TOOL
    RAG -->|向量化| EMB["阿里云百炼 Embedding"]
    RAG -->|全文+向量检索| ES["Elasticsearch 9.5"]
    IMG -->|图片本体| MINIO["MinIO 对象存储"]
    TOOL -->|OpenFeign| PRAC["PracticeModule (8102)<br/>查询用户错题"]
    TOOL -.->|MCP SSE| USER["UserModule (8101)<br/>MCP 工具服务"]
    AI --> DB["MySQL (ezpracticeexercises)"]
    AI --> LOG["LoggingModule 审计日志"]
```

**一句话记住它们的关系**：
- **对话 (`chat`) 是总入口**：用户在网页聊天时，它会先问 **知识库 (`rag`)** 找参考资料、带上 **工具 (`tool`)** 给模型查错题，再把消息发给内置模型或 **用户自建供应商 (`chat/provider`)**，通过 SSE 一字一字推给前端。
- **生图 (`imagegen`) 是独立能力**：复用 `chat/provider` 里用户配置的 `IMAGE` 类型模型画图，图片存进 MinIO，前端通过后端代理安全取图。

---

## 2. 项目目录速查（包与核心文件地图）

当你打开 `AIModule/src/main/` 时，记住下面这张地图就不会迷路：

```text
AIModule/src/main/
├── resources/
│   ├── application.yaml              # 总入口配置（端口 8105、Nacos、按顺序 import 下面 6 个文件）
│   └── config/
│       ├── ai.yaml                   # Spring AI 密钥/地址（供 Embedding 和老演示接口用）
│       ├── rag.yaml                  # 知识库配置（ES、索引名、检索参数、上传限制）
│       ├── chat.yaml                 # 正式对话配置（模型列表、档位、SSE、自建供应商、桌宠）
│       ├── imagegen.yaml             # AI 生图配置（MinIO 地址、提示词/张数/大小上限）
│       ├── ai_mcp_server.yaml        # MCP 客户端配置（连 UserModule:8101/sse）
│       └── persistence.yaml          # MySQL、MyBatis-Plus、Seata 配置
└── java/org/leon/aimodule/
    ├── AiModuleApplication.java      # 启动类（@SpringBootApplication + @EnableFeignClients）
    ├── chat/                         # 【子系统一 & 二】对话 + 供应商
    │   ├── config/                   # ChatProperties（绑定 chat.*）、ChatStreamExecutorConfig（线程池）
    │   ├── web/                      # 对话/流式/桌宠 Controller + ChatExceptionHandler
    │   │   └── dto/controller/       # 遗留演示接口 AiChatdemoController、网关测试 AiController
    │   ├── service/                  # 会话管理、上下文拼装、模型/档位解析、桌宠鉴权
    │   ├── stream/                   # SSE 流式编排核心（ChatStreamService、WebClient 直连网关、思考链切句）
    │   ├── provider/                 # 用户自建模型供应商 CRUD、AES-GCM 加密、防 SSRF 校验、探活
    │   ├── repo/ & mapper/ & entity/ # ai_conversation / ai_message 数据库操作
    ├── rag/                          # 【子系统三】RAG 知识库
    │   ├── config/                   # RagProperties（绑定 rag.*）、ElasticsearchConfig、EsClientFactory
    │   ├── index/                    # IndexBootstrap（启动建索引）、IndexMappings、RagIndexWriter
    │   ├── parse/ & chunk/           # 文档解析（UTF-8/GBK）、Token 计数与切片（ChunkPlanner）
    │   ├── embedding/                # SpringAiEmbeddingClient + EmbeddingGateway（分批并发重试）
    │   ├── ingest/                   # 入库编排（RagDocumentService）+ 事务落库（RagChunkPersister）
    │   ├── search/                   # 混合检索（BM25 + kNN）、权限过滤、Java 侧 RRF 融合
    │   ├── qa/                       # RagContextService（把检索结果拼成 Prompt 给对话层）
    │   ├── web/                      # 文档管理/检索/Ping Controller、管理员守卫、AiExceptionHandler
    │   └── dev/                      # RagDevSeedRunner（开发测试种子数据）
    ├── imagegen/                     # 【子系统四】AI 生图
    │   ├── config/                   # ImageGenProperties（绑定 imagegen.*）
    │   ├── web/                      # ImageGenController + ImageGenExceptionHandler
    │   ├── service/                  # ImageGenService（校验、路由、调上游、存 MinIO、记审计）
    │   ├── gateway/                  # OpenAiImageGateway（POST /images/generations）
    │   └── minio/                    # MinioImageObjectStore（懒加载 MinIO 客户端与桶）
    ├── tool/                         # 【子系统五】正式对话可用的 Function Calling 工具
    │   ├── ChatTool.java             # 工具统一接口
    │   ├── ToolRegistry.java         # 启动时自动收集所有 ChatTool Bean
    │   ├── WrongQuestionsTool.java   # “查错题”工具实现
    │   └── PracticeFeign/            # OpenFeign 调用 PracticeModuleServer
    └── demo/
        └── OrderTools.java           # 演示用本地订单工具（仅当 MCP 不可用时给 /agent 兜底）
```

---

## 3. 配置加载与生效全链路（最核心！）

初学者最常问：**“我改了 yaml 里的一个值，它是怎么跑到 Java 代码里的？为什么有时候改了不生效？”**

### 3.1 配置加载顺序与覆盖规则

打开 `AIModule/src/main/resources/application.yaml`，可以看到 `spring.config.import` 按顺序引入了多个配置源。
**铁律：越靠后的文件优先级越高，同名 key 后面的会覆盖前面的！**

```text
优先级从低到高（下面的覆盖上面的）：
1. classpath:config/ai.yaml             （随 jar 打包，Spring AI 基础模型与 Embedding）
2. classpath:config/rag.yaml            （随 jar 打包，RAG 参数）
3. classpath:config/chat.yaml           （随 jar 打包，对话与供应商参数）
4. classpath:config/imagegen.yaml       （随 jar 打包，生图与 MinIO 参数）
5. classpath:config/ai_mcp_server.yaml  （随 jar 打包，MCP 客户端）
6. classpath:config/persistence.yaml    （随 jar 打包，MySQL / MyBatis / Seata）
   -------- 以上 6 个不加 optional:，缺任何一个都会立刻启动失败 --------
7. optional:nacos:AIServer.yaml         （Nacos 远程配置，可覆盖上面的默认值）
8. nacos:common-jwt.yaml                （Nacos 公共 JWT 配置，支持动态刷新）
9. nacos:AiLocal.properties             （Nacos 里的密钥/本地变量，支持动态刷新）
10. optional:file:F:/AAAJAVA/code/ezPracticeExercises/config/local.properties
                                        （本机密钥文件，已 gitignore，不进 git 和 jar）
```

> 💡 **为什么要用 `${变量名:默认值}`？**
> 比如 `rag.yaml` 里写 `uris: ${ES_URIS:https://127.0.0.1:9200}`，意思是：优先去 Nacos 的 `AiLocal.properties`、本机 `config/local.properties` 或操作系统环境变量里找 `ES_URIS`；如果没配，就用冒号后面的默认值 `https://127.0.0.1:9200`。
> 而像 `api-key: ${EZ_NVIDIA_API_KEY:}` 冒号后面为空，说明没配密钥时值为空字符串 `""`。

### 3.2 关键配置 → 绑定类 → 生效位置全景表

这张表能帮你把 **yaml 每一段** 和 **Java 代码** 一一对应起来：

| 配置文件 | 配置前缀 / 关键项 | 绑定到哪个 Java 类 | 真正生效的位置与作用 |
|---------|------------------|-------------------|---------------------|
| `ai.yaml` | `spring.ai.openai.api-key`<br/>`spring.ai.openai.base-url` | Spring AI 自动配置 + 被 `chat.yaml` 通过 `${spring.ai.openai.*}` 引用 | **一源两用**：既给 Spring AI `ChatClient` 用，也作为正式对话内置模型的默认密钥与地址 |
| `ai.yaml` | `spring.ai.openai.chat.options.model` | Spring AI `ChatClient.Builder` | **仅给遗留演示接口用**（`AiChatdemoController` 的 `/ai/chat`、`/book`、`/student`、`/agent`），**正式对话不用它！** |
| `ai.yaml` | `spring.ai.openai.embedding.*` | Spring AI `EmbeddingModel` Bean | 注入到 `SpringAiEmbeddingClient`，供 `EmbeddingGateway` 调用阿里云百炼 `text-embedding-v3`（1024 维） |
| `chat.yaml` | `chat.default-model` / `chat.models` / `chat.efforts` / `chat.default-effort` | `ChatProperties` (`@ConfigurationProperties("chat")`) | `ConversationService.catalog()` 返回给前端下拉框；`EffortResolver` 把档位(`Low`~`Max`) 翻译成 `temperature` + `max_tokens` |
| `chat.yaml` | `chat.context-max-tokens` (8000) | `ChatProperties` | `ContextAssembler.assemble()` 倒序拼接历史对话时的 Token 预算上限 |
| `chat.yaml` | `chat.stream-core-threads` / `max-threads` / `stream-timeout-ms` / `heartbeat-interval-seconds` | `ChatProperties` → `ChatStreamExecutorConfig` | 创建无队列线程池 `chatStreamExecutor`（满额直接报“服务繁忙”）和心跳线程 `chatHeartbeatExecutor`（每 15 秒发 ping 防代理断连） |
| `chat.yaml` | `chat.thinking-enabled` / `max-step-chars` / `max-steps` | `ChatProperties` | `ThinkingTracker` + `ReasoningSentenceSplitter` 控制思考链总开关、每句长度与最多步数 |
| `chat.yaml` | `chat.upstream-idle-timeout-seconds` (60) | `ChatProperties` | `OpenAiStreamChatModelGateway.execute()` 中 WebClient `.timeout(...)`，防止上游大模型卡死不吐字 |
| `chat.yaml` | `chat.provider.*`（尤其 `encryption-key`、`allow-http`、`probe-timeout-seconds`） | `ProviderProperties` (`@ConfigurationProperties("chat.provider")`) | `ApiKeyCryptoService`（AES-GCM 加解密主密钥）、`BaseUrlGuard`（是否放行 http）、`ProviderProbe`（探活超时）、`ProviderService`（数量配额） |
| `chat.yaml` | `chat.openai-compat.*`（`api-key`、`user-name`、`conversation-title`、`effort`） | `ChatProperties.OpenAiCompat` | `OpenAiCompatAuthenticator` 校验桌宠 Bearer Key；**留空=路由返回 503 关闭**；`OpenAiCompatConversations` 决定对话落到哪个账号 |
| `rag.yaml` | `spring.servlet.multipart.max-file-size` (20MB) | Spring Boot Servlet 容器 | **上传第一道闸门**，必须 ≥ `rag.ingest.max-file-bytes`，否则进不到 Controller 就抛框架异常 |
| `rag.yaml` | `rag.elasticsearch.*` | `RagProperties.Elasticsearch` | `ElasticsearchConfig` → `EsClientFactory.create()` 构建 ES 9.5 官方客户端（含 HTTPS CA 证书） |
| `rag.yaml` | `rag.index.*`（`auto-create`、别名、物理索引名） | `RagProperties.Index` | `@ConditionalOnProperty` 控制 `IndexBootstrap` 启动自动建索引；`IndexRegistry` / `RagIndexWriter` / `RetrievalService` 读写目标索引 |
| `rag.yaml` | `rag.analyzer` (`ik` / `cjk`) | `RagProperties` | `IndexMappings` 建 ES 索引时决定 `content` 字段用 IK 中文分词还是 CJK 分词（建索引后不可直接改） |
| `rag.yaml` | `rag.admin-names` | `RagProperties` | `RagAdminGuard` 管理员白名单（上传/删除官方库、`retrieval/debug` 需命中，空名单=全部拒绝） |
| `rag.yaml` | `rag.embedding.*` / `rag.search.*` / `rag.ingest.*` | `RagProperties` | 分别作用于 `EmbeddingGateway`（分批/并发/维度）、`HybridQueryBuilder` & `RrfFusion`（kNN/BM25/RRF 参数）、`RagDocumentService`（上传限制） |
| `rag.yaml` | `rag.dev-seed.enabled` (默认 `false`) | `@ConditionalOnProperty` | 设为 `true` 时启动触发 `RagDevSeedRunner`，向空知识库自动灌入 5 条排序算法测试语料 |
| `imagegen.yaml` | `imagegen.minio.*` / `imagegen.limits.*` | `ImageGenProperties` (`@ConfigurationProperties("imagegen")`) | `MinioImageObjectStore`（懒连接 MinIO 桶）、`ImageGenService`（校验提示词长度/张数/大小/超时） |
| `ai_mcp_server.yaml` | `spring.ai.mcp.client.*` | Spring AI MCP Client 自动配置 | 连接 `http://localhost:8101/sse`（`UserModule`）并暴露 `ToolCallbackProvider` Bean 给 `AiChatdemoController` |
| `persistence.yaml` | `spring.datasource.*` / `mybatis-plus.*` / `seata.*` | Spring Boot / MyBatis-Plus / Seata | 连接本地 MySQL `ezpracticeexercises` 数据库与分布式事务配置 |

---

## 4. 服务启动时自动执行了什么？

当你运行 `AiModuleApplication.main()` 启动服务时，Spring 容器内部会按顺序完成以下关键初始化：

1. **启用 Feign 客户端**：`AiModuleApplication` 标有 `@EnableFeignClients`，扫描并生成 `PracticeFeign` 代理对象，后续通过 Nacos 调用 `PracticeModuleServer`（8102 端口）。
2. **加载全部配置并绑定属性类**：按第 3.1 节顺序加载 yaml/Nacos/local.properties，把值注入 `ChatProperties`、`ProviderProperties`、`RagProperties`、`ImageGenProperties`。
3. **初始化线程池 (`ChatStreamExecutorConfig`)**：
   - `chatStreamExecutor`：核心 4、最大 16、使用 `SynchronousQueue`（无排队队列，并发满立刻拒绝报“服务繁忙”）。
   - `chatHeartbeatExecutor`：单线程定时池，专门给 SSE 长连接发 `ping` 心跳。
4. **连接 Elasticsearch 并自动建索引**：
   - `ElasticsearchConfig` 用 `EsClientFactory` 创建 ES 9.5 客户端（绕开 Boot 默认的 8.x 自动配置）。
   - 因为 `rag.index.auto-create=true`，`IndexBootstrap`（实现 `ApplicationRunner`）会在启动完成时自动执行 `ensureKbIndex()` 和 `ensureQuestionIndex()`。**注意：如果 ES 没启动，它只打 WARN 日志，不会让 AIModule 启动失败**（RAG 定位为增强能力，不能拖死主服务）。
5. **自动注册对话工具 (`ToolRegistry`)**：
   - Spring 把所有实现了 `ChatTool` 接口并带 `@Component` 的类（目前是 `WrongQuestionsTool`）注入 `ToolRegistry` 构造函数，按 `tool.name()` 存入 Map。
6. **初始化 MCP 客户端（仅 `ai_mcp_server.yaml` 开启时）**：
   - Spring AI MCP Client 会连接 `http://localhost:8101/sse`（`UserModule`）。⚠️ **注意**：如果 `spring.ai.mcp.client.enabled=true` 且 `UserModule` 没启动，MCP 客户端握手失败会导致 `AIModule` 启动报错；若本地只想调试 AIModule，可临时将 `ai_mcp_server.yaml` 里的 `enabled` 设为 `false`，`AiChatdemoController` 会自动降级为本地 `OrderTools`。
7. **MinIO 客户端不会在启动时连接**：
   - `MinioImageObjectStore` 刻意采用**懒初始化**（第一次生图或取图时才连 MinIO 并建桶），避免 MinIO 没开时拖死整个 `AIModule`。

---

## 5. 请求入口、鉴权与统一返回格式

### 5.1 请求怎么拿到“当前用户是谁”？

`AIModule` 里几乎所有业务接口都会看到 `@RequestHeader("X-User-Name") String userName`，**前端其实并不会自己传这个头！** 它的真实链路如下：

1. 前端请求带着 `Authorization: Bearer <JWT>` 访问网关 `GatewayModule`。
2. 网关的 `JwtAuthGlobalFilter` 校验 JWT 合法性，解析出 `username` 和 `userId`。
3. 网关**先删掉客户端可能伪造的** `X-User-Name`、`X-User-Id`、`X-Internal-Token` 以及原始 `Authorization` 头，再注入真实的：
   - `X-User-Name: <用户名>`
   - `X-User-Id: <用户ID>`
   - `X-Internal-Token: <内部令牌>`
4. 转发给 `AIModule(8105)`，各个 Controller 直接读 `X-User-Name` 即可安全确认身份。

**唯一例外 —— 桌宠通道 (`POST /ai/v1/chat/completions`)**：
- 桌宠客户端（`dsh-pet`）只会发标准 OpenAI 的 `Authorization: Bearer <服务键>`，没有登录 JWT。
- 因此 `JwtAuthGlobalFilter` 的 `WHITE_LIST` 精确放行了完整路径 `"/ai/v1/chat/completions"`（不注 `X-User-Name`，保留 `Authorization` 头）。
- 请求到达 `OpenAiCompatController` 后，由 `OpenAiCompatAuthenticator` 拿请求头里的 Bearer Token 与 `chat.openai-compat.api-key` 做防时序攻击比对（`MessageDigest.isEqual`），通过后使用配置里的 `chat.openai-compat.user-name` 作为归属账号。

### 5.2 统一响应格式（初学者易踩坑！）

> ⚠️ **注意纠正**：本仓库 `CommonJwt` 里的 `Result<T>` 成功码是 **`1`**，失败码是 **`0`**（不是 `200`！）。

- **普通 JSON 接口（对话管理、供应商、RAG、生图）**：
  - 成功：HTTP 200，`{"code": 1, "msg": "success", "data": ...}`
  - 业务拒绝 / 参数错：仍返回 **HTTP 200**，`{"code": 0, "msg": "中文错误原因", "data": null}`
- **SSE 流式对话接口 (`POST /ai/chat/completions/stream`)**：
  - 建流前就拒绝（如会话不存在、上一条还在生成）：返回 **HTTP 200 + `Result(code=0)` JSON**（由 `ChatExceptionHandler` 手写响应体，绕过 Accept 协商避免 406）。
  - 建流成功后：返回 `Content-Type: text/event-stream`，按事件流推送。
- **桌宠 OpenAI 兼容接口 (`POST /ai/v1/chat/completions`)**：
  - 因为要兼容官方 OpenAI SDK，错误时由 `OpenAiCompatController` 局部 `@ExceptionHandler` 接管，返回真实 **HTTP 400 / 401 / 503 / 500** + `{"error": {"message": "...", "code": "..."}}`。

---

## 6. 子系统一：智能对话与 SSE 流式回复（`chat`）

这是 `AIModule` 最核心、流程最丰富的子系统。它不仅管多轮对话持久化，还把 **RAG 检索**、**工具调用**、**思考链**、**用户自建模型** 全部串联了起来。

### 6.1 全部接口清单

| 控制器文件 | 方法与路径 | 作用 | 调用的核心 Service |
|-----------|-----------|------|-------------------|
| `ChatConversationController` | `GET /ai/chat/models` | 获取可用模型清单（内置 + 个人已启用的 CHAT 模型）与思考档位 | `ConversationService.catalog()` |
| `ChatConversationController` | `POST /ai/chat/conversations` | 新建会话（校验模型与档位，落 `ai_conversation`） | `ConversationService.create()` |
| `ChatConversationController` | `GET /ai/chat/conversations` | 分页拉取会话列表（基于 `updateTime+id` 游标分页 `CursorCodec`） | `ConversationService.list()` |
| `ChatConversationController` | `GET /ai/chat/conversations/{id}/messages` | 分页拉取会话内历史消息（按 `beforeId` 往前翻） | `MessageQueryService.page()` |
| `ChatConversationController` | `PATCH /ai/chat/conversations/{id}` | 重命名会话标题 | `ConversationService.rename()` |
| `ChatConversationController` | `DELETE /ai/chat/conversations/{id}` | 软删除会话（`status=0`） | `ConversationService.softDelete()` |
| `ChatStreamController` | `POST /ai/chat/completions/stream` | **发起一轮流式对话（SSE 核心入口）** | `ChatStreamService.prepare()` + `subscribeAsync()` |
| `ChatStreamController` | `POST /ai/chat/messages/{id}/stop` | 中断正在生成的回答（支持单机直接掐断 & 多实例 DB 兜底） | `ChatStreamService.stop()` |
| `OpenAiCompatController` | `POST /ai/v1/chat/completions` | **桌宠 OpenAI 兼容流式入口**（复用 `ChatStreamService`） | `OpenAiCompatAuthenticator` + `OpenAiCompatConversations` + `ChatStreamService` |

### 6.2 跟着代码走一遍：发一条消息到流式回复结束

设计上采用经典 **三段式架构**：**T1（事务内准备 DB）→ 流式期间零 DB 写入 → T3（一次 UPDATE 收尾）**。这样既保证数据一致性，又不会在长达几十秒的流式输出中占着数据库连接！

```mermaid
sequenceDiagram
    autonumber
    participant FE as 前端
    participant CTL as ChatStreamController
    participant SVC as ChatStreamService
    participant DB as MySQL (ai_conversation/ai_message)
    participant RAG as RagContextService
    participant GW as OpenAiStreamChatModelGateway
    participant TOOL as ToolRegistry / WrongQuestionsTool
    participant LLM as 上游大模型

    FE->>CTL: POST /ai/chat/completions/stream
    CTL->>SVC: T1: prepare(cmd, userName) [@Transactional]
    SVC->>DB: 校验归属 + 清理超时僵尸流 + 检查是否 BUSY
    SVC->>SVC: ModelResolver + EffortResolver 解析模型/温度/思考开关
    SVC->>DB: 插入 user 消息 + assistant(streaming) 占位行 + 自动命名会话
    SVC->>SVC: ContextAssembler 按 8000 token 倒序拼历史上下文
    SVC-->>CTL: 返回 PreparedTurn

    CTL->>CTL: 设 no-cache / X-Accel-Buffering:no<br/>建 SseEmitter + 启动 15s ping 心跳
    CTL->>SVC: subscribeAsync(prepared, channel)
    CTL-->>FE: 返回 SseEmitter 建立长连接

    Note over SVC: 在 chatStreamExecutor 线程池异步执行 run()
    SVC-->>FE: SSE event: meta (会话/消息ID、模型、是否支持思考)

    opt useRag == true (默认开启)
        SVC->>RAG: retrieve(question, userName, ragOptions)
        RAG-->>SVC: 返回带 [n] 编号的参考资料 + citations
        SVC-->>FE: SSE event: sources (引用来源卡片)
    end

    loop streamLoop (最多 5 轮工具调用)
        SVC->>GW: stream(context, params, systemPrompt, tools, route)
        GW->>LLM: WebClient POST /v1/chat/completions (stream=true)
        LLM-->>GW: SSE 增量帧 (reasoning_content / content / tool_calls / usage)
        alt 普通思考与正文帧
            GW-->>SVC: onChunk(reasoning) -> ThinkingTracker 切句
            SVC-->>FE: SSE event: thought_step
            GW-->>SVC: onChunk(text) -> 关闭思考发 thought_end，累加内存 buffer
            SVC-->>FE: SSE event: thought_end -> delta
        else 模型要求调工具 (finish_reason = tool_calls)
            SVC->>TOOL: execute(argumentsJson, userName)
            TOOL-->>SVC: 返回 JSON 结果，作为 role=tool 塞回 context 再问模型
        end
    end

    Note over SVC: T3 收尾: registry.remove 抢到唯一门票
    SVC->>DB: 一次 UPDATE 写入完整 content、status=done、token 用量
    SVC->>SVC: AuditRecorder.recordAiCall 记录 AI 审计日志
    SVC-->>FE: SSE event: token_usage -> done -> close
```

#### 关键实现细节（读源码时的重点）

1. **为什么模型参数分两层解析（`ModelResolver` + `EffortResolver`）？**
   - 用户选的模型 key 有两种：
     - **内置模型**（如 `deepseek-ai/deepseek-v4.1-flash`）：查 `chat.yaml` 的 `chat.models`，`route = null`，走服务端统一 `chat.api-key` 和 `chat.base-url`。
     - **个人供应商模型**（格式 `u:{providerId}:{modelId}`，由 `ModelSelection` 识别）：由 `UserModelCatalogService.resolve()` 查库验证归属并解密 API Key，构造 `ProviderRoute`（直连用户自己的服务商地址和密钥）。
   - `EffortResolver` 只负责把档位（`Low`/`Medium`/`High`/`Extra`/`Max`）翻译成 `temperature` 和 `maxTokens`，**绝不偷偷换模型**；同时计算最终思考开关：`chat.thinking-enabled && 模型支持思考 && 用户未手动关闭`。

2. **上下文怎么防止超长？（`ContextAssembler.java`）**
   - 用 `TokenCounter`（jtokkit `cl100k_base`）算 token。
   - **最新一条用户问题绝不截断**：如果单条问题自己就超过 `chat.context-max-tokens`（默认 8000），直接抛 `ChatRejectException("消息过长，超出上下文预算")`。
   - 历史消息**从最新往回累加**，放不下就停；如果截断后第一条变成了 `assistant`，会剥掉开头的 `assistant`，保证发给模型的历史一定从 `user` 开始。

3. **为什么正式对话不用 Spring AI 的 `ChatClient`，而自己写了 `OpenAiStreamChatModelGateway`？**
   - 源码注释写得很透彻：本项目使用 Spring AI `1.0.0-M7`，它的 `ChatCompletionMessage` 没有 `reasoning_content` 字段，推理模型的思考内容在反序列化时会被直接丢弃。
   - 因此项目用 Spring 自带的 `WebClient` 直连 `/v1/chat/completions`，显式带上 `stream_options: {"include_usage": true}`，手动解析 `delta.reasoning_content`、`delta.content`、`delta.tool_calls` 和 `usage`。

4. **思考链怎么变成前端一行行的“思考步骤”？（`ThinkingTracker` + `ReasoningSentenceSplitter`）**
   - 推理模型吐出的 `reasoning_content` 是碎字流，直接推给前端体验不好且不入库。
   - `ThinkingTracker` 用 `ReasoningSentenceSplitter` 按标点切分成可读短句（受 `chat.thinking-max-step-chars=120` 和 `thinking-max-steps=12` 限制），逐条发 `thought_step` 事件；当第一帧正文 `content` 到达时，立即收口发 `thought_end(seconds)` 告知前端思考耗时。

5. **SSE 事件类型一览（`ChatEvent.java`）**：

| SSE `event:` 名 | 什么时候发 | 携带内容说明 |
|----------------|-----------|-------------|
| `meta` | 建流后第一帧 | `conversationId`、`messageId`、`modelKey`、`effort`、`supportsThinking` |
| `sources` | RAG 检索命中时（正文前） | 命中的参考资料引用列表（书名、章节、页码、余弦相似度） |
| `thought_step` | 收到推理短句时 | 一条可读思考短句 `text` |
| `thought_end` | 从思考进入正文时 | 思考总耗时 `seconds` |
| `delta` | 每收到正文增量时 | 正文片段 `text` |
| `token_usage` | 上游结束带 usage 时 | `promptTokens`、`completionTokens`、`reasoningTokens` |
| `error` | 上游调用异常时 | `errorCode`、`msg`、`retryable`（401/403 不可重试，429/5xx 可重试） |
| `done` | 流的最后一帧 | `finishReason`（`done` / `length` / `upstream`） |
| `ping` | 每 15 秒定时器直发 | 心跳保活，防止 Nginx/代理掐断空闲长连接 |

6. **并发安全与“唯一收尾门票”（`ChatStreamRegistry`）**：
   - 用户点“停止”、浏览器断连、超时、上游正常结束可能同时发生。
   - `ChatStreamService.claim(stream)` 调用 `registry.remove(messageId)`——**只有成功从 `ConcurrentHashMap` 里把自己摘掉的那条线程，才允许执行 T3 落库写终态**，彻底杜绝“done 覆盖 truncated”之类的竞态 Bug。

7. **桌宠兼容接口 (`OpenAiCompatController`) 怎么复用对话链路？**
   - 桌宠只发 OpenAI 格式的 `messages` 数组。控制器里的 `Turn.from()` **只取最后一条 `user` 消息落库，丢掉桌宠自己带的旧历史**（因为历史由 `ContextAssembler` 从数据库组装，不然会重复两份），把 `system` 消息透传为 `systemPromptOverride`（人设），自动归入名为 `桌宠对话` 的固定会话，再通过 `OpenAiSseChannel` 把内部 `ChatEvent` 翻译成标准 OpenAI SSE 帧并在结尾补 `data: [DONE]`。
   - 当同时开启 RAG 和桌宠人设时，`ChatStreamService.joinSystemPrompt()` 强制**资料块在前、人设在后**，防止角色语气盖过“必须基于资料回答”的约束。

---

## 7. 子系统二：用户自建模型供应商（`chat/provider`）

允许用户在设置页添加自己的 OpenAI 兼容服务商（如 SiliconFlow、OpenRouter、自建 OneAPI 等），并配置聊天或生图模型。

### 7.1 接口清单（`ProviderController`，前缀 `/ai/chat/providers`）

| 方法 | 路径 | 说明 |
|-----|------|------|
| `GET` | `/ai/chat/providers` | 查看当前用户的供应商及旗下模型列表（API Key 仅返回脱敏掩码如 `sk-1...abcd`） |
| `POST` | `/ai/chat/providers` | 新增供应商（校验 URL、配额、加密存储 Key） |
| `PUT` | `/ai/chat/providers/{providerId}` | 更新供应商（支持换名/换地址/换 Key/启停） |
| `DELETE` | `/ai/chat/providers/{providerId}` | 删除供应商及其下属模型 |
| `POST` | `/ai/chat/providers/{providerId}/models` | 在供应商下添加模型（需声明 `modelType`: `CHAT`/`IMAGE` 等） |
| `PUT` | `/ai/chat/providers/{providerId}/models/{modelId}` | 编辑模型信息（显示名、是否支持思考、启停） |
| `DELETE` | `/ai/chat/providers/{providerId}/models/{modelId}` | 删除模型 |
| `POST` | `/ai/chat/providers/{providerId}/test` | **测试连接探活** |

### 7.2 四大核心机制（文件级对应）

1. **API Key 绝不明文落库 (`ApiKeyCryptoService.java`)**：
   - 使用 **AES-256-GCM**（随机 12 字节 nonce）加密，数据库存 `api_key_ciphertext` + `api_key_nonce` + 脱敏掩码。
   - 主密钥来自 `chat.provider.encryption-key`（环境变量/Nacos 的 `EZ_PROVIDER_ENCRYPTION_KEY`）。**如果没配主密钥，加解密直接抛出中文提示拒绝服务，绝不退化成明文保存！**
2. **BaseURL 归一化与防 SSRF 闸门 (`BaseUrlGuard.java`)**：
   - 禁止指向 `localhost`、`127.0.0.1`、`10.x`、`172.16-31.x`、`192.168.x`、`169.254.x` 及 IPv6 内网段，防止服务端被当成跳板攻击内网。
   - 默认强制 `https`（只有本地开发把 `chat.provider.allow-http` 设为 `true` 才允许 `http`）。
   - 自动剥离末尾斜杠并在缺少 `/v1` 时补齐 `/v1`，避免运行时拼出 `/v1/v1/chat/completions`。
3. **智能探活不花冤枉钱 (`ProviderProbe.java`)**：
   - 聊天供应商：发极小请求 `POST {baseUrl}/chat/completions`（`content="ping"`, `max_tokens=1`），因为很多兼容端点不实现 `/models`。
   - 生图 / RAG 供应商：发 `GET {baseUrl}/models`，避免探活一次就真正花钱画一张图。
4. **按能力分流 (`UserModelCatalogService.java`)**：
   - 供应商有 `service_types`（CSV 如 `CHAT,IMAGE`），模型有 `model_type`（`CHAT`/`IMAGE`）。
   - 对话页只展示 `CHAT` 模型（`choices()`），生图页只展示 `IMAGE` 模型（`imageChoices()`），两者都必须在供应商 `service_types` 覆盖范围内，防止把画图模型选进聊天框。
   - 对话选了个人模型时，**`ChatStreamService` 会自动关闭工具调用（`supportsTools=false`）**，防止不支持 Function Calling 的第三方端点直接报 400。

---

## 8. 子系统三：RAG 知识库（`rag`）

RAG（检索增强生成）负责把用户上传的教材/笔记切分成小块、变成向量存入 Elasticsearch，并在对话或搜索时用“关键词 + 语义向量”混合检索出最相关的片段。

### 8.1 接口清单

| 控制器 | 方法与路径 | 权限 | 说明 |
|-------|-----------|------|------|
| `RagDocumentController` | `POST /ai/kb/documents` | `personal`=登录用户<br/>`official`=管理员 | 上传文档（`multipart/form-data`）并同步完成解析→切片→落库→向量化→写 ES |
| `RagDocumentController` | `GET /ai/kb/documents` | 登录用户 | 列出所有官方库 + 本人个人库文档（`beforeId` 游标分页） |
| `RagDocumentController` | `GET /ai/kb/documents/{id}` | 官方或本人 | 查看文档详情 |
| `RagDocumentController` | `GET /ai/kb/documents/{id}/chunks` | 官方或本人 | 查看切片明细（排查“为何搜不到”的神器，正文截断前 500 字） |
| `RagDocumentController` | `POST /ai/kb/documents/{id}/reindex` | 官方或本人 | **补录重放**：把未写入 ES 的切片（`pending`/`failed`）重新向量化并写 ES |
| `RagDocumentController` | `POST /ai/kb/documents/{id}/reindex/force` | 官方或本人 | **强制重放**：清空 ES 旧切片 + 重置 MySQL 状态后全部重新向量化（会重新计费） |
| `RagDocumentController` | `DELETE /ai/kb/documents/{id}` | `official`=管理员<br/>`personal`=本人 | 删除文档（**铁律：先删 ES，再删 MySQL**） |
| `KbSearchController` | `POST /ai/kb/search` | 登录用户 | 混合检索（BM25 + kNN → Java 侧 RRF 融合） |
| `KbSearchController` | `POST /ai/retrieval/debug` | 仅管理员 | 调参排查接口：分别展开 BM25 前 50 名与 kNN 前 50 名原始得分 |
| `KbPingController` | `GET /ai/kb/ping` | 无（标有 `@LogIgnore`） | 检查 ES 集群连通性、版本号与已有索引别名 |

### 8.2 文档入库全链路（精准到文件、方法与配置）

```text
POST /ai/kb/documents
  └─ RagDocumentController.upload()
       ├─ 校验文件非空、scope 合法；official 时调用 RagAdminGuard.requireAdmin()（读 rag.admin-names）
       └─ RagDocumentService.ingest(IngestCommand)
            ├─ 1. 校验：文件大小 <= rag.ingest.max-file-bytes (20MB)、扩展名在 allowed-extensions (txt/md/markdown/text)
            ├─ 2. SHA-256 去重：查 (scope, owner_name, file_hash)
            │     ├─ 已存在且 indexed → 直接返回旧文档（省 embedding 费用）
            │     └─ 已存在且 failed  → 清理旧行重传
            ├─ 3. PlainTextDocumentParser.parse()
            │     └─ UTF-8 严格解码（REPORT 模式），失败再退 GBK；去 BOM；剥掉 Markdown 标题的 # 前缀
            ├─ 4. ChunkPlanner.plan() + TokenCounter (jtokkit cl100k_base)
            │     └─ 段落→句子→token硬切；单片 <= 500 token，相邻重叠 60 token；自动维护最多 3 层 chapter_path
            ├─ 5. 【事务内】RagChunkPersister.persist()  <-- 拆成独立 Bean 防止 @Transactional 自调用失效！
            │     └─ 写 rag_document (status=chunking) + 批量写 rag_chunk (index_status=pending，不存向量！)
            ├─ 6. 【事务外】EmbeddingGateway.embed() → SpringAiEmbeddingClient → 阿里云百炼 text-embedding-v3
            │     └─ 读 ai.yaml 的 spring.ai.openai.embedding.*；按 batch-size=10 分批，concurrency=4 并发，失败指数退避重试 3 次，校验 1024 维
            ├─ 7. 【事务外】RagIndexWriter.write() → ES 别名 ai_kb_chunk (物理索引 ai_kb_chunk_v1)
            │     └─ 批量 bulk 写入，铁律：ES 的 _id == rag_chunk.id；写完立刻 refresh 让用户马上搜到
            └─ 8. 回写状态：rag_chunk.index_status=indexed，rag_document.status=indexed
```

> 💡 **为什么向量不存 MySQL，而切片正文 `content` 必须存 MySQL？**
> 1. 1024 维 float 向量每条约 4KB，MySQL 存了也没法做向量检索，只会撑爆磁盘；
> 2. MySQL 里的 `rag_chunk.content` 是**事实源**——以后换向量模型、ES 挂了或建新索引，直接读 `rag_chunk.content` 调 `reindex` 即可重建 ES，无需用户重新上传文件。

### 8.3 混合检索与 RRF 融合链路

```text
POST /ai/kb/search  （或由对话层的 RagContextService.retrieve() 内部调用）
  └─ RetrievalService.searchKnowledge()
       ├─ 1. EmbeddingGateway.embed(List.of(query)) → 把用户问题变成 1024 维向量
       ├─ 2. PermissionFilters.build() → 构建权限与学科过滤器（official 或本人 personal；subjectId 0=通用或本学科+通用）
       │     ⚠️ 铁律：同一份权限 filter 必须同时塞给 BM25 和 kNN 两条腿，漏一条就会泄露他人私有库！
       ├─ 3. HybridQueryBuilder 分别查 ES（各取前 rank-window-size=50 条）：
       │     ├─ 腿 A（BM25 关键词）：multi_match 查 title^2（权重×2）和 content（IK 分词）
       │     └─ 腿 B（kNN 语义向量）：查 vec 字段（cosine，k=20，numCandidates=100，相似度闸门 similarity=0.55）
       │          └─ ES cosine 分数反解公式：cosine = 2 * _score - 1
       └─ 4. RrfFusion.fuse()（Java 侧融合，因为 ES 原生 RRF 需要付费 Platinum 许可）
             └─ score(doc) = Σ 1 / (60 + rank_leg)，按得分降序取前 topK 条（默认 6，上限 20）
```

### 8.4 RAG 是怎么接入对话的？（胶水层 `RagContextService`）

- 对话层 (`ChatStreamService`) **绝不直接调用 `RetrievalService`**，只调唯一的胶水层 `RagContextService.retrieve(question, userName, ragOptions)`。
- `RagContextService` 做两件事：
  1. 拼出带 `[1]`、`[2]` 编号和书名/章节/页码的资料文本，交给 `ChatStreamService` 拼进 `systemPrompt`；
  2. 生成结构化的 `List<RagCitation>`，作为 SSE 的 `sources` 事件发给前端渲染出处卡片。
- **容错降级**：如果 ES 挂了或检索抛异常，`ChatStreamService` 会捕获异常打 WARN 日志，自动降级为不带资料的普通对话，绝不让用户聊不了天。

---

## 9. 子系统四：AI 生图与 MinIO 回源（`imagegen`）

AI 生图没有内置默认模型，**完全使用用户在设置页自建的 `IMAGE` 类型模型**，生成的图片落入本地 MinIO 对象存储。

### 9.1 接口清单（`ImageGenController`，前缀 `/ai/imagegen`）

| 方法 | 路径 | 说明 |
|-----|------|------|
| `GET` | `/ai/imagegen/models` | 获取当前用户已启用的生图模型列表（来自 `ai_user_model.model_type = 'IMAGE'`） |
| `POST` | `/ai/imagegen/generations` | 提交提示词生成图片，落 MinIO 后返回 `objectKey` 与代理取图路径 `/ai/imagegen/files/...` |
| `GET` | `/ai/imagegen/files/{*objectKey}` | 后端代理回源取图（校验该 `objectKey` 归属当前用户，防越权看别人的图） |

### 9.2 生图与取图完整流程

1. **生图 (`ImageGenService.generate`)**：
   - 校验提示词长度（`<= imagegen.limits.max-prompt-chars=2000`）、数量（`<= max-images-per-request=4`）、尺寸白名单（`256x256`、`512x512`、`1024x1024`、`1024x1792`、`1792x1024`）。
   - 调用 `UserModelCatalogService.resolveImage(userName, modelKey)` 校验归属并解密出上游 `baseUrl`、`apiKey`、`upstreamModel`。
   - 调用 `OpenAiImageGateway.generate()` 发送 `POST {baseUrl}/images/generations`（超时读 `request-timeout-seconds=120`，优先要求 `response_format=b64_json`；若上游只给 `url`，下载前也会过 `BaseUrlGuard.isBlockedHost()` 防 SSRF）。
   - 校验单张图不超过 `max-image-bytes=20MB`，调用 `MinioImageObjectStore.put()` 存入 MinIO 桶 `ai-images`（`objectKey` 带有用户归属前缀，由 `ImageObjectKeys.build()` 生成）。
   - 调用 `AuditRecorder.recordAiCall()` 记一条 `SERVICE_IMAGE` 审计日志。
2. **取图 (`ImageGenController.file`)**：
   - ⚠️ 前端不能直接用 `<img src="/ai/imagegen/files/...">`，因为 `<img>` 标签不会带 `Authorization` JWT 头，会被网关 401 拦住！必须用带 Token 的 `fetch` 拉成 Blob URL 渲染。
   - `ImageGenService.file()` 先用 `ImageObjectKeys.ownedBy(objectKey, userName)` 验归属，**越权一律返回“图片不存在”**（不泄露别人的 key 是否存在），通过后再从 MinIO 流式回传并带 1 小时私有缓存头。

---

## 10. 子系统五：AI 工具调用（`tool`）与 MCP / 演示接口（`demo`）

初学者看代码时最容易把这两套工具搞混，请直接看下面的对比表：

| 维度 | 套路 A：正式对话 Function Calling（`tool/`） | 套路 B：MCP Client + 演示接口（`demo/` + `AiChatdemoController`） |
|-----|-------------------------------------------|----------------------------------------------------------------|
| **谁在用？** | 正式流式对话 `POST /ai/chat/completions/stream` | 遗留/演示接口 `GET /agent`、`GET /ai/chat`、`GET /book`、`GET /student` |
| **底层框架** | 自研协议：`OpenAiStreamChatModelGateway` 手写 OpenAI `tools` 字段 | Spring AI `ChatClient` + `spring-ai-starter-mcp-client` |
| **配置文件** | 无需额外配置，扫描 `@Component` 自动生效 | `ai_mcp_server.yaml` + `ai.yaml`（`chat.options.model`） |
| **已有工具** | `WrongQuestionsTool`（工具名 `query_wrong_questions`） | 远程 MCP（`UserModule:8101/sse`）或降级本地 `OrderTools`（查模拟订单） |
| **跨服务方式** | `PracticeFeign`（OpenFeign + Nacos 调 `PracticeModuleServer` `/incorrectlyQuestions/list`） | MCP over SSE（连 `http://localhost:8101/sse`） |

### 10.1 正式对话如何调“查错题”工具？（源码级链路）

当你在正式对话里问 **“帮我看看我最近做错了哪些题”** 时：
1. `ChatStreamService.run()` 从 `ToolRegistry.all()` 拿到 `WrongQuestionsTool`，由 `OpenAiStreamChatModelGateway.toWireTools()` 转成 OpenAI `tools` JSON Schema 发给大模型。
2. 大模型判断需要查错题，不直接回答，而是返回 `finish_reason = "tool_calls"`，以及工具名 `query_wrong_questions` 和参数 `{"subjectId": null, "limit": 10}`。
3. `ChatStreamService.streamLoop()` 识别出工具调用轮（期间不向前端吐噪音文本），调 `WrongQuestionsTool.execute(argumentsJson, userName)`。
4. `WrongQuestionsTool` 通过 `PracticeFeign.list(userName, subjectId, limit)`，经 Nacos 找到 `PracticeModuleServer` 拉取该用户未掌握的错题列表并转成 JSON 字符串。
5. `ChatStreamService` 把 `assistant(tool_calls)` 和 `tool(执行结果JSON)` 两条消息追加进 `context`，递归开启下一轮 `streamLoop()`（最多 5 轮）。
6. 大模型拿到真实错题数据后，流式生成针对性的复习建议推给前端！

> 🛠️ **想给正式对话新增一个工具？只需 2 步**：
> 1. 在 `org.leon.aimodule.tool` 下新建类实现 `ChatTool` 接口，加上 `@Component`；
> 2. 写好 `name()`、`description()`、`parametersSchema()` 和 `execute()`。
> `ToolRegistry` 会在启动时自动收录，**一行 `ChatStreamService` 代码都不用改！**

---

## 11. 数据库表、异常处理与审计日志

### 11.1 MySQL 核心 6 张表（位于 `ezpracticeexercises` 库）

| 表名 | 所属子系统 | 对应 Entity / Mapper | 核心职责与关键设计 |
|-----|-----------|---------------------|-------------------|
| `ai_conversation` | 对话 | `AiConversation` / `AiConversationMapper` | 会话元数据（标题、默认模型、档位、预览、软删标记 `status`） |
| `ai_message` | 对话 | `AiMessage` / `AiMessageMapper` | 每条 `user`/`assistant` 消息、状态（`streaming`/`done`/`failed`/`truncated`/`superseded`）、幂等唯一键 `(conversation_id, client_msg_id)` |
| `ai_user_model_provider` | 供应商 | `AiUserModelProvider` / `AiUserModelProviderMapper` | 用户自建供应商（`base_url`、`service_types` CSV、AES-GCM 密文与 nonce） |
| `ai_user_model` | 供应商 | `AiUserModel` / `AiUserModelMapper` | 供应商下挂载的模型（`model_key`、`model_type` 区分 `CHAT`/`IMAGE`、`supports_thinking`） |
| `rag_document` | RAG | `RagDocument` / `RagDocumentMapper` | 知识库文档元数据、状态流转、唯一去重键 `(scope, owner_name, file_hash)` |
| `rag_chunk` | RAG | `RagChunk` / `RagChunkMapper` | 切片正文 `content` 与索引状态；**主键 `id` = ES 的 `_id`**；刻意不存向量 |

### 11.2 4 套异常处理器（互不干扰的包级隔离）

`AIModule` 刻意不写一个全局一刀切的异常处理器，而是按子系统分包隔离：

| 处理器类 | 生效范围 | 响应形态 |
|---------|---------|---------|
| `ChatExceptionHandler` | `org.leon.aimodule.chat` | 手写 **HTTP 200 + `Result(code=0)` JSON**（防止 SSE 请求因 `Accept: text/event-stream` 协商报 406；若 SSE 已开始输出则静默返回不污染流） |
| `OpenAiCompatController` 局部 `@ExceptionHandler` | 仅 `/ai/v1/chat/completions` | 手写 **HTTP 400/401/503/500 + `{"error": ...}`**，优先级高于包级 Advice，专供 OpenAI SDK / 桌宠解析 |
| `AiExceptionHandler` | `org.leon.aimodule.rag` | 返回 **HTTP 200 + `Result(code=0)`**；ES 连接异常统一脱敏为 `"检索服务暂时不可用"` |
| `ImageGenExceptionHandler` | `org.leon.aimodule.imagegen` | 手写 **HTTP 200 + `Result(code=0)`**（防止取图端点 `Accept: image/*` 协商不出 JSON） |

### 11.3 审计日志如何生效（`LoggingModule`）

`AIModule/pom.xml` 引入了 `org.leon:LoggingModule`，自动获得双轨审计：
- **轨道 A（接口调用自动 AOP）**：所有 Controller 接口默认自动记录请求耗时、用户与状态；像 `KbPingController.ping()` 这类高频探活接口加上 `@LogIgnore` 即可跳过。
- **轨道 B（AI 用量精准埋点）**：`ChatStreamService`（对话结束/中断/失败时）和 `ImageGenService`（生图成功/失败时）调用 `AuditRecorder.recordAiCall(AiCallEvent)`，记录供应商、模型、Token 消耗与耗时。

---

## 12. 初学者本地启动与高频报错速查

### 12.1 本地跑通 AIModule 需要准备什么？

1. **必选基础服务**：
   - **MySQL 3306**（库 `ezpracticeexercises`，执行过 `db/migration/` 下的建表脚本）
   - **Nacos 8848**（注册中心 + 配置中心 `common-jwt.yaml` / `AiLocal.properties`）
   - **密钥文件**：`F:/AAAJAVA/code/ezPracticeExercises/config/local.properties` 或 Nacos `AiLocal.properties` 中按需提供：
     - `EZ_NVIDIA_API_KEY`（对话内置模型 Key）
     - `DASHSCOPE_API_KEY`（阿里云百炼 Embedding Key，做 RAG 必填）
     - `EZ_PROVIDER_ENCRYPTION_KEY`（用户自建供应商加密主密钥，用供应商功能必填）
     - `EZ_PET_API_KEY`（桌宠接口密钥，用 `/ai/v1/chat/completions` 必填）
2. **按功能选开的服务**：
   - 要用 **RAG 知识库** → 启动 **Elasticsearch 9.5 (9200)**（确保 `rag.elasticsearch.ca-cert-path` 指向本机证书）
   - 要用 **AI 生图** → 启动 **MinIO (9000)**
   - 要用 **查错题工具** → 启动 **PracticeModule (8102)**
   - 要用 **MCP 工具** → 先启动 **UserModule (8101)**（否则请把 `ai_mcp_server.yaml` 的 `enabled` 改为 `false`）
   - 要走完整前端鉴权 → 启动 **GatewayModule**

### 12.2 常见报错 5 秒定位表

| 你看到的报错 / 现象 | 真正原因 | 改哪里立刻解决 |
|-------------------|---------|--------------|
| 启动报错连不上 `localhost:8101/sse` | `ai_mcp_server.yaml` 开启了 MCP 客户端，但 `UserModule` 没启动 | 先启动 `UserModule`，或临时把 `ai_mcp_server.yaml` 里 `client.enabled` 改为 `false` |
| 调 `/ai/chat/providers` 提示“服务端未配置 API Key 加密主密钥” | `chat.provider.encryption-key` (`EZ_PROVIDER_ENCRYPTION_KEY`) 为空 | 在 `config/local.properties` 或 Nacos 配置任意强随机字符串给 `EZ_PROVIDER_ENCRYPTION_KEY` |
| 桌宠调 `/ai/v1/chat/completions` 返回 **503** | `chat.openai-compat.api-key` (`EZ_PET_API_KEY`) 或 `user-name` 留空，路由按设计自关 | 在 `config/local.properties` 配置 `EZ_PET_API_KEY`，并在 `chat.yaml` 确认 `user-name` 非空 |
| 填自建供应商 `http://...` 报“baseUrl 必须使用 https” | `chat.provider.allow-http` 默认 `false`（安全护栏） | 若确需连本机/内网自建网关，本地调试把 `chat.yaml` 里 `chat.provider.allow-http` 改为 `true`（注意内网 IP 仍会被 `BaseUrlGuard` 拦截） |
| 知识库上传大文档直接报 Spring 框架异常而非中文提示 | `spring.servlet.multipart.max-file-size` 小于 `rag.ingest.max-file-bytes` | 确保 `rag.yaml` 中 `multipart.max-file-size` ≥ `rag.ingest.max-file-bytes` |
| 知识库上传官方库或调 `/ai/retrieval/debug` 报“仅管理员可访问” | 当前 `X-User-Name` 不在 `rag.admin-names` 白名单里 | 在 Nacos 或 `rag.yaml` 的 `RAG_ADMIN_NAMES` 填入你的用户名（逗号分隔） |
| 对话时提示“上一条回答仍在生成” | 同一会话存在 `status='streaming'` 且未满 5 分钟的消息 | 等上一条结束、调 `/ai/chat/messages/{id}/stop` 中断，或等待 `stale-stream-reap-minutes`（默认 5 分钟）自动回收 |
| 生图提示“图片存储不可用，请检查 MinIO 配置” | MinIO (9000) 未启动或账号密码不对 | 启动本地 MinIO，核对 `imagegen.yaml` 的 `endpoint`/`access-key`/`secret-key` |
| 前端 `<img>` 直接引用 `/ai/imagegen/files/...` 报 401 | 网关要求 `Authorization` 头，`<img>` 不会自动带 | 改用带 JWT 头的 `fetch` 拉取二进制再 `URL.createObjectURL` 展示 |
| 本地直连 `8105` 端口测试接口报“缺少请求头: X-User-Name” | 绕过了网关，没自动注入用户头 | 走网关带 JWT 调用，或在 Apifox/curl 调试直连 8105 时手动加请求头 `X-User-Name: test920` |
