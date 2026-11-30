# LoggingModule 日志审计实现流程与使用指南

> 设计依据：`docs/superpowers/sdd/2026-11-11-logging-module-design.md`  
> 数据库迁移：`db/migration/2026-11-11-logging-audit.sql`  
> 已接入模块：`UserModule`、`PracticeModule`、`AuthModule`、`AIModule`

---

## 一、模块定位与双形态打包

`LoggingModule` 同时承担**基础依赖库（Starter）**与**独立服务**两种角色：

1. **库形态（`LoggingModule-0.0.1-SNAPSHOT.jar`）**：被各业务微服务通过 Maven 依赖引入；通过 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 自动加载 `LoggingAuditAutoConfiguration`，无需在业务模块做额外 Bean 注册。`maven-jar-plugin` 已排除 `application.yaml`，避免污染业务微服务的端口和应用名。
2. **独立服务形态（`LoggingModule-0.0.1-SNAPSHOT-exec.jar`）**：端口 `8104`，Nacos 应用名 `logging-server`，可独立部署启动。

### 核心包结构

```text
LoggingModule/src/main/java/org/leon/loggingmodule/
├── LoggingModuleApplication.java               # 独立服务启动类
├── annotation/
│   ├── LogIgnore.java                          # 逃生舱：跳过轨道 A 自动记录
│   └── LogBiz.java                             # 轨道 C：敏感业务操作注解
├── config/
│   ├── AuditProperties.java                    # logging.audit.* 配置属性绑定
│   └── LoggingAuditAutoConfiguration.java      # Spring Boot 自动装配入口
├── model/
│   ├── AuditEvent.java                         # sealed 顶层审计事件接口
│   ├── ApiCallEvent.java                       # 轨道 A 事件（映射 sys_api_call_log）
│   ├── AiCallEvent.java                        # 轨道 B 事件（映射 sys_ai_call_log）
│   └── BizAuditEvent.java                      # 轨道 C 事件
├── collector/
│   ├── SensitiveDataMasker.java                # 敏感参数与文本脱敏器
│   └── AuditEventCollector.java                # 请求头、IP、耗时、状态码、错误码采集器
├── recorder/
│   └── AuditRecorder.java                      # 轨道 A/B/C 统一异步记录门面（提供 noop()）
├── aspect/
│   ├── ApiCallAuditAspect.java                 # 轨道 A：Controller 边界 @Around 切面
│   └── BizLogAspect.java                       # 轨道 C：@LogBiz @Around 切面
├── storage/
│   ├── AuditMetrics.java                       # received / dropped / persisted / failed 计数器
│   ├── AuditEventSink.java                     # 批量写入抽象接口
│   ├── JdbcAuditBatchWriter.java               # 独立事务批量入库 + AI 用量日汇总 upsert
│   ├── LoggingFallbackSink.java                # 无 DataSource 环境的日志兜底实现
│   └── AsyncAuditStorage.java                  # 有界内存队列 + 定时/批量刷盘 + 故障降级
└── exception/
    └── AuditLoggingException.java              # 日志模块内部异常（绝不向业务抛出）
```

---

## 二、日志记录完整实现流程

### 2.1 启动装配流程（AutoConfiguration）

当任意微服务引入 `LoggingModule` 依赖并启动时，Spring Boot 自动执行 `LoggingAuditAutoConfiguration`（受 `logging.audit.enabled=true` 控制，默认开启），依次注册以下 Bean（全部带 `@ConditionalOnMissingBean`，支持业务覆盖）：

1. `SensitiveDataMasker`：按 `logging.audit.sensitive-fields` 与内置正则做脱敏。
2. `AuditMetrics`：维护 `received`、`dropped`、`persisted`、`failed` 四个 `AtomicLong` 计数器。
3. `AuditEventSink`：
   - 若上下文存在 `DataSource` → 创建 `JdbcAuditBatchWriter`（使用独立 `JdbcTemplate` + `DataSourceTransactionManager` + `PROPAGATION_REQUIRES_NEW`）。
   - 若上下文无 `DataSource`（如单元测试切片）→ 自动降级为 `LoggingFallbackSink`，仅输出结构化摘要日志。
4. `AsyncAuditStorage`：初始化容量为 `queue-capacity`（默认 `10000`）的 `LinkedBlockingQueue` 与单线程后台定时刷盘线程 `audit-log-flusher`。
5. `AuditEventCollector`：绑定当前服务的 `spring.application.name` 作为 `target_service`。
6. `AuditRecorder`：封装校验、补全 `traceId`/`userId`/`userName`、脱敏 `errorMsg` 并提交至 `AsyncAuditStorage`。
7. `ApiCallAuditAspect` & `BizLogAspect`：注册轨道 A 与轨道 C 两个 Spring AOP 切面。

---

### 2.2 端到端时序流程

```mermaid
sequenceDiagram
    autonumber
    participant Client as 客户端
    participant GW as GatewayModule
    participant AOP as ApiCallAuditAspect / BizLogAspect
    participant Ctrl as 微服务 Controller / Service
    participant Col as AuditEventCollector + Masker
    participant Rec as AuditRecorder
    participant Q as AsyncAuditStorage (有界队列)
    participant Sink as JdbcAuditBatchWriter (REQUIRES_NEW)
    participant DB as MySQL (ezpracticeexercises)

    Client->>GW: HTTPS 请求 (携带 JWT)
    GW->>Ctrl: 校验 JWT 后注入 X-User-Id / X-User-Name / X-Internal-Token
    activate AOP
    Note over AOP: 检查 enabled / @LogIgnore / exclude-paths / sample-rate
    AOP->>Ctrl: joinPoint.proceed()
    alt AIModule 对话/生图/RAG（轨道 B）
        Ctrl->>Rec: recordAiCall(AiCallEvent)
        Rec->>Q: offer(AiCallEvent) < 1ms
    end
    Ctrl-->>AOP: 返回结果或抛出异常
    AOP->>Col: collectApiCall(request, response, result, error, costMs)
    Col-->>AOP: 脱敏后的 ApiCallEvent
    AOP->>Rec: recordApiCall(ApiCallEvent)
    Rec->>Q: offer(ApiCallEvent) < 1ms
    deactivate AOP
    Ctrl-->>Client: 原样返回响应或异常（不受审计影响）

    loop 每 5 秒 或 队列满 100 条 或 @PreDestroy
        Q->>Q: drainTo(batch, batchSize) 并按事件类型分组
        Q->>Sink: writeApiCalls / writeAiCalls / writeBizAudits
        Sink->>DB: 独立事务 batchUpdate 写入 sys_api_call_log / sys_ai_call_log / sys_ai_usage_log
    end
```

---

### 2.3 三轨采集机制详解

#### 轨道 A：Controller 层全量接口自动记录（`ApiCallAuditAspect`）
- **切点范围**：`within(org.leon..*)` 且类标注 `@RestController` 或 `@Controller`，且方法标注 `@RequestMapping` / `@GetMapping` / `@PostMapping` / `@PutMapping` / `@DeleteMapping` / `@PatchMapping`。
- **过滤链**：总开关 `enabled` → `@LogIgnore`（方法或类级）→ `exclude-paths`（Ant 风格/前缀匹配）→ `sample-rate` 采样率。
- **采集字段**：
  - `trace_id` / `span_id`：取自 `X-Trace-Id` / `X-Span-Id`，缺失自动生成。
  - `user_id` / `user_name`：取自网关注入的 `X-User-Id` / `X-User-Name`；白名单/未登录请求为 `NULL`。
  - `source_service` / `target_service`：优先 `X-Source-Service`，有 `X-Internal-Token` 默认 `gateway`，否则 `direct`；目标为 `spring.application.name`。
  - `remote_addr`：按 `X-Forwarded-For` 首跳 → `X-Real-IP` → `request.getRemoteAddr()` 依次回溯。
  - `request_uri`、`error_msg`：强制经过 `SensitiveDataMasker` 脱敏并截断。
  - `status_code` / `error_code` / `cost_ms`：记录 HTTP 状态码、业务返回体 `code` 或异常类名、执行耗时（毫秒）。
- **异常透传**：切面捕获业务异常仅用于记录失败日志，随后原样 `throw ex`；审计自身逻辑全包在 `try/catch` 内，绝不干扰主链路。

#### 轨道 B：AI 用量显式埋点（`AuditRecorder.recordAiCall`）
由于 Token 用量仅在流式响应结束帧或上游接口返回后才可知，且需关联 `conversation_id`、`message_id`、`provider`、`upstream_model`，因此由 `AIModule` 在业务终点显式调用：
- **流式对话（`ChatStreamService`）**：在 HTTP 线程的 `subscribeAsync` 中预先捕获 `traceId`、`userId`、`provider`、`modelKey`、`upstreamModel` 和起始时间（避免切换异步线程后丢失请求头），并在四个终态（`onComplete` → `done`、`onError` → `failed`、`truncate` → `truncated`、线程池拒绝 → `failed`）落库。`total_tokens = prompt_tokens + completion_tokens`（`reasoning_tokens` 属于输出拆分，不重复累加）。
- **AI 生图（`ImageGenService.generate`）**：MinIO 上传完成后记录 `service_type = IMAGE`、`status = done`；异常时记录 `failed` 并脱敏错误原因。
- **RAG 检索（`RetrievalService.searchKnowledge`）**：混合检索完成后记录 `service_type = RAG`、`status = done`；异常时记录 `failed`。

#### 轨道 C：业务敏感操作审计（`@LogBiz` + `BizLogAspect`）
- 拦截标注了 `@LogBiz(value = "...", type = "...")` 的方法，记录操作人、`bizType`、`bizDesc`、`handlerMethod`、`success`、`errorMsg`、`costMs`。

---

### 2.4 异步落库、独立事务与故障降级

| 机制 | 实现类 | 行为说明 |
|---|---|---|
| 非阻塞入队 | `AsyncAuditStorage.enqueue` | `LinkedBlockingQueue.offer()`，目标 `< 1 ms`；队列满时丢弃新事件并累加 `dropped` 计数，绝不阻塞业务线程。 |
| 批量/定时刷盘 | `AsyncAuditStorage` | 队列达到 `batch-size`（默认 100）立即触发刷盘；后台线程每 `flush-interval-seconds`（默认 5 秒）刷盘；停机 `@PreDestroy` 自动排空队列。 |
| 独立事务边界 | `JdbcAuditBatchWriter` | 使用独立 `DataSourceTransactionManager` + `TransactionTemplate(PROPAGATION_REQUIRES_NEW)`：业务回滚不撤销审计记录，审计写库失败也不回滚业务。 |
| 按天用量汇总 | `JdbcAuditBatchWriter.writeAiCalls` | 开启 `enable-usage-rollup=true` 时，自动 `ON DUPLICATE KEY UPDATE` 汇总到 `sys_ai_usage_log`；汇总表异常不影响主表 `sys_ai_call_log`。 |
| 数据库不可用降级 | `AsyncAuditStorage.persistGroup` | 捕获所有异常，累加 `failed` 计数并打印 WARN 日志，业务请求完全无感知。 |

---

## 三、脱敏规则与配置项

### 3.1 内置脱敏规则（`SensitiveDataMasker`）
- **敏感键名**：URI 查询参数与文本键值对中命中 `sensitive-fields` 的字段统一替换为 `***`。
- **手机号**：保留前三后四（`13812345678` → `138****5678`）。
- **邮箱**：保留首字符（`leon@example.com` → `l***@example.com`）。
- **身份证号**：保留前四后四（`11010119900101123X` → `1101**********123X`）。
- **Bearer 凭据**：`Bearer xxx` → `Bearer ***`。
- **姓名脱敏**：`maskName("张三丰")` → `张**`。

### 3.2 Nacos / `application.yaml` 配置模板

```yaml
logging:
  audit:
    enabled: true                         # 总开关
    exclude-paths:                        # 排除路径（支持 Ant 模式与前缀）
      - /actuator/**
      - /error
      - /swagger-ui/**
      - /v3/api-docs/**
    sample-rate: 1.0                      # 采样率 0.0~1.0（1.0=全量）
    sensitive-fields:                     # 需要脱敏的字段名
      - password
      - token
      - authorization
      - smsCode
      - idCard
      - phone
    queue-capacity: 10000                 # 有界内存队列容量
    batch-size: 100                       # 单批写库条数
    flush-interval-seconds: 5             # 定时刷盘间隔（秒）
    retention-days: 90                    # API 日志保留天数（预留给归档任务）
    ai-retention-days: 180                # AI 日志保留天数（预留给归档任务）
    enable-usage-rollup: true             # 是否同步按天汇总 sys_ai_usage_log
```

---

## 四、使用方法与各模块接入清单

### 4.1 已接入模块一览

| 模块 | 依赖文件 | 生效轨道 | 已标注接口 / 埋点位置 |
|---|---|---|---|
| **UserModule** | `UserModule/pom.xml` | 轨道 A + 轨道 C | `UserController#delete`（`@LogBiz(type = "USER_DELETE")`） |
| **PracticeModule** | `PracticeModule/pom.xml` | 轨道 A + 轨道 C | `OjController#submit`（`OJ_SUBMIT`）、`PracticeAnswerController#submit`（`PRACTICE_SUBMIT`） |
| **AuthModule** | `AuthModule/pom.xml` | 轨道 A + 轨道 C | `AuthController#login`（`AUTH_LOGIN`）、`logout`（`AUTH_LOGOUT`）、`register`（`AUTH_REGISTER`） |
| **AIModule** | `AIModule/pom.xml` | 轨道 A + 轨道 B + `@LogIgnore` | `ChatStreamService`（`CHAT`）、`ImageGenService`（`IMAGE`）、`RetrievalService`（`RAG`）、`KbPingController#ping`（`@LogIgnore`） |

### 4.2 新模块快速接入

1. **添加 Maven 依赖**（零代码改动即可启用轨道 A）：
   ```xml
   <dependency>
       <groupId>org.leon</groupId>
       <artifactId>LoggingModule</artifactId>
       <version>0.0.1-SNAPSHOT</version>
   </dependency>
   ```
2. **跳过无需记录的接口（健康检查 / 高频心跳）**：
   ```java
   @LogIgnore
   @GetMapping("/ping")
   public Result<String> ping() {
       return Result.success("pong");
   }
   ```
3. **标记敏感业务操作（轨道 C）**：
   ```java
   @LogBiz(value = "提交OJ判题", type = "OJ_SUBMIT")
   @PostMapping("/submit")
   public Result<OjSubmitVO> submit(...) { ... }
   ```
4. **新增自定义 AI 埋点（轨道 B）**：
   ```java
   @Autowired(required = false)
   private AuditRecorder auditRecorder = AuditRecorder.noop();

   auditRecorder.recordAiCall(AiCallEvent.builder()
           .userName(userName)
           .serviceType("EVAL")          // 可扩展任意服务类型，无需改表
           .provider("deepseek")
           .modelKey("deepseek-chat")
           .upstreamModel("deepseek-chat")
           .promptTokens(promptTokens)
           .completionTokens(completionTokens)
           .costMs(costMs)
           .status(AiCallEvent.STATUS_DONE)
           .build());
   ```

---

## 五、数据库初始化与常用查询

### 5.1 建表脚本（首次部署必做）

对本地 MySQL `ezpracticeexercises` 执行一次：

```sql
SOURCE db/migration/2026-11-11-logging-audit.sql;
```

该脚本会创建三张表：`sys_api_call_log`、`sys_ai_call_log`、`sys_ai_usage_log`（无 `IF NOT EXISTS`，重复执行报错属刻意设计，防止表结构漂移）。

### 5.2 常用审计查询 SQL

```sql
-- 1. 查看指定用户最近 20 条接口调用记录
SELECT create_time, trace_id, target_service, http_method, request_uri,
       status_code, error_code, error_msg, cost_ms
FROM sys_api_call_log
WHERE user_name = 'leon'
ORDER BY create_time DESC
LIMIT 20;

-- 2. 按天、服务类型、模型统计 AI 调用次数与 Token 消耗
SELECT DATE(create_time) AS stat_date, service_type, model_key,
       COUNT(*) AS calls,
       SUM(prompt_tokens) AS prompt_sum,
       SUM(completion_tokens) AS completion_sum,
       SUM(total_tokens) AS total_sum
FROM sys_ai_call_log
WHERE status = 'done'
GROUP BY DATE(create_time), service_type, model_key
ORDER BY stat_date DESC, total_sum DESC;

-- 3. 查看按用户按天汇总表
SELECT stat_date, user_id, user_name, service_type, model_key, total_tokens
FROM sys_ai_usage_log
ORDER BY stat_date DESC, total_tokens DESC
LIMIT 50;
```

---

## 六、构建验证与常见问题排查

### 6.1 本地验证命令（JDK 21）

```powershell
# 1. 运行 LoggingModule 全量单测（含脱敏、异步队列降级、H2 独立事务批量写库、AOP 切面）并打包
mvn -pl LoggingModule -am test package

# 2. 运行 AIModule 轨道 B 埋点及相关单测
mvn -pl AIModule -am test -Dtest=AiAuditRecordingTest,ChatStreamServiceTest,ChatStreamWriteCountTest,ImageGenServiceTest -Dsurefire.failIfNoSpecifiedTests=false

# 3. 联合校验全部已接入模块编译
mvn -pl LoggingModule,UserModule,PracticeModule,AuthModule,AIModule -am test-compile
```

### 6.2 常见问题排查

- **调用接口后表里没有立刻看到数据**：默认每 `5` 秒或积满 `100` 条批量刷盘，等待 5 秒后再查；同时检查是否命中 `exclude-paths` 或标注了 `@LogIgnore`。
- **控制台出现 `[audit] 批量写入 ... 失败` 告警**：检查是否已在 `ezpracticeexercises` 库执行 `db/migration/2026-11-11-logging-audit.sql`；此告警已降级处理，不会影响业务接口返回。
- **`user_id` / `user_name` 为 `NULL`**：请求未经过网关 JWT 校验（如登录/注册等白名单接口，或绕过网关直连下游未带 `X-User-Id`/`X-User-Name`）。
- **业务方法抛异常回滚但日志表仍有记录**：属预期行为，审计写入使用 `PROPAGATION_REQUIRES_NEW` 独立事务，确保异常调用也能留痕。
