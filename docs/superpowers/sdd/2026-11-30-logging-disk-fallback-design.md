# LoggingModule 本地磁盘持久化与故障补录设计文档

> 目标读者：后端开发、架构评审。  
> 关联设计：`docs/superpowers/sdd/2026-11-11-logging-module-design.md`（补齐 §8.2「本地文件兜底」）。  
> 交付形态：本阶段仅输出设计方案，**评审确认后再进行代码实现**。

---

## 一、背景与设计目标

当前 `LoggingModule` 已完成「有界内存队列（`AsyncAuditStorage`） → 批量独立事务写库（`JdbcAuditBatchWriter`）」的主链路。但在以下三种异常场景下，审计事件仍会丢失：

1. **数据库短暂不可用 / 维护 / 网络抖动**：`JdbcAuditBatchWriter` 写库抛异常，当前仅累加 `failed` 计数并丢弃。
2. **突发流量导致内存队列打满**：`LinkedBlockingQueue.offer()` 失败，当前直接丢弃新事件。
3. **服务停机时数据库恰好不可用**：`@PreDestroy` 排空队列写库失败，内存残余事件丢失。

### 设计目标

| 目标 | 说明 |
|---|---|
| 零丢失兜底 | 写库失败、队满溢出或停机写库失败时，事件自动落盘为本地 JSONL 文件。 |
| 自动补录（Replay） | 数据库恢复后，后台低频任务自动将兜底文件按批回写至 MySQL，避免人工介入。 |
| 磁盘安全护栏 | 支持单文件大小滚动、目录总容量上限与按天过期清理，绝不打满宿主机磁盘。 |
| 零侵入现有架构 | 复用现有 `AuditEvent` / `AsyncAuditStorage` / `AuditEventSink` / `AuditMetrics` / `LoggingAuditAutoConfiguration`，不改变业务模块调用方式，不新增第三方依赖（直接复用 Jackson + JDK `java.nio.file`）。 |
| 安全合规 | 仅落盘已经过 `SensitiveDataMasker` 脱敏后的事件对象，磁盘文件不含密码、Token 等明文凭据。 |

---

## 二、整体架构与数据流

```mermaid
flowchart TD
    REC[AuditRecorder] -->|offer < 1ms| Q[AsyncAuditStorage<br/>LinkedBlockingQueue]

    Q -->|正常批量/定时刷盘| JDBC[JdbcAuditBatchWriter<br/>PROPAGATION_REQUIRES_NEW]
    JDBC -->|成功| DB[(MySQL 审计表)]

    JDBC -->|写库失败 / 停机写库失败| DISK[DiskAuditFileWriter<br/>logs/audit-fallback/*.jsonl]
    Q -->|队列已满 overflow| DISK
    Q -->|mode=ALWAYS 双写模式| DISK

    DISK -->|按天 + 单文件大小滚动| FILES[(audit-YYYY-MM-DD-seq.jsonl)]

    REPLAY[DiskAuditReplayer<br/>定时扫描 每60秒] -->|1. 切分/读取非活跃文件| FILES
    REPLAY -->|2. 按 batch-size 反序列化| JDBC
    REPLAY -->|3. 全部成功| ARCH[(archived/ 或删除)]
    REPLAY -->|坏行隔离| CORR[(corrupted/)]
```

### 两种运行模式（`logging.audit.disk.mode`）

| 模式 | 行为 | 适用场景 |
|---|---|---|
| `FALLBACK`（默认） | 正常只写 MySQL；仅在写库失败、队满溢出或无库降级时落盘 | 生产/测试环境默认推荐，零额外磁盘 I/O |
| `ALWAYS` | 每次刷盘在写库的同时同步追加到本地 JSONL 文件（不触发重放，避免重复入库） | 需要本地审计双留痕、离线归档或对接 Filebeat/ELK |

---

## 三、模块分层与新增类设计

在现有 `org.leon.loggingmodule.storage` 下新增 `disk` 子包，与现有类职责边界清晰：

```text
LoggingModule/src/main/java/org/leon/loggingmodule/
├── config/
│   ├── AuditProperties.java                  # [修改] 新增内部类 Disk（logging.audit.disk.*）
│   └── LoggingAuditAutoConfiguration.java    # [修改] 自动装配 DiskAuditFileWriter / DiskAuditReplayer
├── storage/
│   ├── AuditMetrics.java                     # [修改] 新增 diskWritten / diskFailed / diskReplayed 计数
│   ├── AsyncAuditStorage.java                # [修改] 写库失败 / 队满 / ALWAYS 模式回调 DiskAuditFileWriter
│   └── disk/
│       ├── DiskMode.java                     # [新增] 枚举：FALLBACK / ALWAYS
│       ├── DiskAuditRecord.java              # [新增] JSONL 行包装（eventType / schemaVersion / failedAt / payload）
│       ├── DiskAuditFileWriter.java          # [新增] 线程安全追加写、按天/大小滚动、容量与过期清理
│       └── DiskAuditReplayer.java            # [新增] 定时扫描兜底文件，批量回写 AuditEventSink 并归档
```

---

## 四、核心机制详细设计

### 4.1 磁盘文件格式（JSON Lines）

采用 **JSONL（每行一条完整 JSON）**，便于追加写、流式逐行读取、单行坏数据隔离，且人类可读、可直接被 ELK/Filebeat 采集：

```json
{"schemaVersion":1,"eventType":"API","failedAt":"2026-11-30T10:05:12.123","payload":{"traceId":"abc123","userId":7,"userName":"leon","sourceService":"gateway","targetService":"UserModuleServer","httpMethod":"GET","requestUri":"/user/profile","statusCode":200,"costMs":18,"createTime":"2026-11-30T10:05:10.001"}}
{"schemaVersion":1,"eventType":"AI","failedAt":"2026-11-30T10:05:12.124","payload":{"traceId":"def456","userId":7,"userName":"leon","serviceType":"CHAT","modelKey":"deepseek-chat","promptTokens":120,"completionTokens":80,"totalTokens":200,"costMs":850,"status":"done","createTime":"2026-11-30T10:05:11.200"}}
```

- **文件命名**：`{dir}/audit-{yyyy-MM-dd}-{seq}.jsonl`（如 `logs/audit-fallback/audit-2026-11-30-001.jsonl`）。
- **子目录结构**：
  - `{dir}/`：待重放或活跃写入的 `.jsonl` 文件
  - `{dir}/archived/`：重放成功后移入的归档文件（当 `delete-after-replay=false` 时）
  - `{dir}/corrupted/`：JSON 解析失败的坏行隔离文件，防止阻塞正常补录

### 4.2 写入与滚动策略（`DiskAuditFileWriter`）

1. **线程安全**：内部持有 `ReentrantLock`，所有追加写、文件切分（rotate）与清理操作串行化，保证 JSONL 行不交错。
2. **按天 + 按大小滚动**：
   - 跨自然日或当前文件大小超过 `max-file-size-mb`（默认 `50 MB`）时，关闭当前流并递增序号创建新文件。
   - 提供 `rotateActiveFile()` 方法：当 `DiskAuditReplayer` 准备补录时，先把当前活跃文件滚动封口，再只读取已封口文件，彻底避免边写边删的并发竞争。
3. **三道磁盘防爆护栏**：
   - 单文件上限：`max-file-size-mb`（默认 `50 MB`）。
   - 总目录上限：`max-total-size-mb`（默认 `500 MB`），写入前检查总字节数，超限时按修改时间从旧到新删除旧文件（优先清理 `archived/`，再清理最旧 `.jsonl`）。
   - 过期清理：`max-retention-days`（默认 `7` 天），定期清理超期本地文件。
4. **队列溢出时的性能保护**：
   - `AsyncAuditStorage.enqueue()` 仍保持 `< 1 ms` 非阻塞目标：若队列满且开启磁盘兜底，通过独立的单线程低容量缓冲或快速异步提交给 `DiskAuditFileWriter`（不让业务线程直接等待磁盘 fsync）；若连兜底也失败，仅递增 `dropped` / `diskFailed` 计数，绝不抛异常。

### 4.3 故障自动补录流程（`DiskAuditReplayer`）

仅在 `disk.enabled=true`、`disk.mode=FALLBACK`、`disk.replay-enabled=true` 且当前 `AuditEventSink` 为真实数据库写入器（`JdbcAuditBatchWriter`）时启用：

1. **定时触发**：`ScheduledExecutorService`（守护线程 `audit-disk-replayer`）每 `replay-interval-seconds`（默认 `60` 秒）执行一轮。
2. **文件封口与排序**：调用 `writer.rotateIfNonEmpty()` 将活跃文件封口，按文件名升序扫描 `{dir}/*.jsonl`（保证按时间顺序补录）。
3. **分批流式回写**：
   - `BufferedReader` 逐行读取，按 `batch-size` 攒批并按 `eventType` 分组（`API` / `AI` / `BIZ`）。
   - 单行反序列化失败 → 写入 `{dir}/corrupted/` 并继续处理后续行，不中断整文件。
   - 调用 `JdbcAuditBatchWriter` 批量入库：
     - **全部成功**：更新 `metrics.addDiskReplayed(count)`，将文件移入 `archived/`（或按 `delete-after-replay=true` 直接删除）。
     - **写库仍失败（DB 尚未恢复）**：立即中止本轮扫描，原文件保持不动，等待下一轮重试。
4. **部分成功与幂等说明**：
   - 若一个文件有多批，前几批成功、中间某批失败，为避免重复插入，可将已成功批次数之外的剩余行重写回临时文件并原子替换原文件（`Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`），保证下轮只补录未成功部分。

---

## 五、配置项设计（Nacos / `application.yaml`）

在现有 `logging.audit` 下新增 `disk` 段（全部提供合理默认值，现有模块无需修改配置即可生效）：

```yaml
logging:
  audit:
    enabled: true
    queue-capacity: 10000
    batch-size: 100
    flush-interval-seconds: 5
    disk:
      enabled: true                  # 是否启用磁盘持久化
      mode: FALLBACK                 # FALLBACK（失败/溢出兜底） | ALWAYS（同步落盘双写）
      dir: logs/audit-fallback       # 本地落盘目录（相对应用工作目录或绝对路径）
      max-file-size-mb: 50           # 单文件滚动阈值（MB）
      max-total-size-mb: 500         # 目录总容量上限（MB）
      max-retention-days: 7          # 本地文件最长保留天数
      replay-enabled: true           # FALLBACK 模式下是否自动重放补录到 DB
      replay-interval-seconds: 60    # 自动重放扫描间隔（秒）
      delete-after-replay: false     # 重放成功后：false=移入 archived/，true=直接删除
```

### 运维指标扩展（`AuditMetrics`）

在原有 4 个指标基础上新增 3 个磁盘指标：
- `logging.audit.events.disk_written`：落盘事件总数
- `logging.audit.events.disk_failed`：落盘失败总数
- `logging.audit.events.disk_replayed`：从磁盘成功补录回 DB 的事件总数

---

## 六、测试验证计划（实现阶段）

1. **`DiskAuditFileWriterTest`**：
   - 验证 `ApiCallEvent` / `AiCallEvent` / `BizAuditEvent` JSONL 序列化与反序列化字段无损（含 `LocalDateTime`、`Long`、`Integer`）。
   - 验证单文件超阈值自动滚动命名（`-001` → `-002`）。
   - 验证总容量超限时自动淘汰最旧文件。
2. **`DiskAuditReplayerTest`（基于 H2 内存库）**：
   - 模拟 DB 宕机 → `AsyncAuditStorage` 写库失败自动落盘 → DB 恢复 → `DiskAuditReplayer` 补录成功并归档文件，验证 H2 `sys_api_call_log` / `sys_ai_call_log` 数据完整。
   - 验证坏行（非法 JSON）被隔离到 `corrupted/` 且不阻塞同文件其他合法记录补录。
   - 验证部分批次失败时剩余行原子保留，不重复补录已成功批次。
3. **`AsyncAuditStorageTest` 扩展**：
   - 验证队满溢出时事件落盘且不阻塞主线程。
   - 验证 `ALWAYS` 模式下正常写库同时落盘。
