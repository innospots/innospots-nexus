# Node Runtime 持久化设计

## 1. 文档定位

- 状态：草案
- 范围：`<root>` 租户目录约定、会话 JSONL、会话元数据、会话索引、用量、审计、run 状态
- 关联：[ai-runtime-design.md](ai-runtime-design.md)、[ai-runtime-memory.md](ai-runtime-memory.md)

pi 原生不使用 SQLite；本模块也不引入关系型数据库。**唯一的业务可变数据是会话与记忆**。

术语：

| 记号 | 含义 |
|------|------|
| `<root>` | 部署根目录（`createNexusAi({ dataDir })`）；含 `secrets.env`、`config/` 与各租户目录 |
| `<tenantDir>` | 某租户的数据目录，恒为 `<root>/<tenantId>`；未提供租户编号时是 `<root>/default` |
| `<dataDir>` | 运行态数据根的同义词，等价于 `<tenantDir>`（SDK 内部参数名） |

## 2. 存储总览

| 数据 | 位置 | 生命周期 | 真源 |
|------|------|----------|------|
| 会话正文 | `<tenantDir>/sessions/*.jsonl` | 持久 | SessionManager |
| 会话元数据 | 同一 JSONL 的 `custom` / `session_info` entry | 持久 | SessionManager |
| 记忆正文 | `<tenantDir>/memory/<agent>/<owner>.md` | 持久 | 记忆文件 |
| 记忆 journal | `<tenantDir>/memory/<agent>/<owner>.journal.jsonl` | 持久 | journal |
| 会话索引 | 进程内缓存 | 进程 | 可重建 |
| 文件操作审计 | `<tenantDir>/audit/file-ops-YYYYMMDD.jsonl` | 持久 | 审计文件 |
| 密钥 | `<root>/secrets.env` 与 `<tenantDir>/secrets.env` | 持久 | dotenv 文件 |
| 运行时日志目录 | `<tenantDir>/logs` | 预留 | 尚无写入方 |
| 临时文件 | `<tenantDir>/tmp` | 进程 | 可清理 |
| 文件软删除 | `<tenantDir>/trash` | 持久（受保留期约束） | 软删除文件 |
| 文件沙箱根 | `<tenantDir>/workspace` | 进程 | 可清理 |
| run 状态 | 进程内存 Map | 进程 | 无持久化 |
| 配置 | ConfigSource / YAML | 只读 | 配置文件 |

**没有 `ai_*` 表，没有 `node:sqlite`。**

### 2.1 `logs` 的现状

`createNexusAi` 会创建 `<tenantDir>/logs`，但当前**没有任何代码向该目录写文件**。
它是为后续运行日志预留的目录，不要按「已有日志可供排查」使用。
诊断信息目前通过 `onEvent` 事件与 journal 文件输出。

### 2.2 宿主落地约定

SDK 不决定根目录的取值，由宿主传入。推荐约定：

| 场景 | 根目录 |
|------|--------|
| 本地开发（Shell BFF） | `<host-cwd>/.nexus-ai` |
| 生产部署 | 持久化卷上的独立目录，禁止放在代码目录内 |

**目录按租户分片**，所有运行态数据都落在某个租户目录下：

```text
<root>/
├── secrets.env              # 全局密钥，跨租户共享（0600，绝不提交）
├── config/                  # 全局 YAML 配置，跨租户共享
├── default/                 # 默认租户：未提供租户编号时使用
│   ├── sessions/
│   ├── memory/<agent>/<owner>.md
│   ├── memory/<agent>/<owner>.journal.jsonl
│   ├── audit/file-ops-YYYYMMDD.jsonl
│   ├── workspace/
│   ├── trash/
│   ├── tmp/
│   ├── logs/
│   └── secrets.env          # 可选：覆盖全局密钥
└── <tenantId>/              # 其他租户，结构同上
```

规则：

- **未提供租户编号时使用 `default`**。不存在「根目录平铺」形态，
  避免同一份数据在两种布局间摇摆。
- 租户隔离靠目录实现，**不需要修改 pi `SessionManager` 的加载逻辑**：
  每个租户实例持有独立的 `sessions` 与 `memory` 目录。
- 密钥查找顺序：`<root>/<tenantId>/secrets.env` → `<root>/secrets.env`。
  租户可只覆盖个别键，其余回落全局。
- 租户编号只允许 `[A-Za-z0-9._-]`，拒绝 `..`、`/`、`\`，防止路径逃逸。
- `<root>` 必须排除在版本控制之外；Shell 侧已声明 `.nexus-ai/`。
- `<root>` 不得与 `FileRoot` 重叠（见 config 中 FileRoot 校验）。
- 目录由 `createNexusAi` 自动创建，宿主无需预建。
- 新增子目录必须同时更新本节与 `DATA_SUBDIRS`，`test/layout.test.ts` 会校验同步。

约束：

- `<root>` 必须**排除在版本控制之外**：整目录加入 `.gitignore`。
  Shell 侧已声明 `.nexus-ai/`。
- `<root>`、`<tenantDir>` 均不得与 `FileRoot` 重叠（见 config 中 FileRoot 校验）。
- 目录由 `createNexusAi` 自动创建，宿主无需预建。
- 新增子目录必须同时更新本节与 `createNexusAi` 的初始化列表，避免文档漂移。

## 3. 会话文件

### 3.1 位置与命名

```text
<tenantDir>/sessions/<timestamp>_<session-id>.jsonl
```

- `sessionDir` 固定为 `<tenantDir>/sessions`，必须显式传给 SessionManager。
- `virtualCwd` 固定为 `<tenantDir>/workspace`，避免泄露宿主路径。
- 禁止回退到 `~/.pi/agent/sessions`。

### 3.2 格式

- 首行 `session` header：`{"type":"session","version":3,...}`。
- 后续 entry 通过 `id`/`parentId` 组成 append-only 树。
- 原生 entry 类型：`message`、`model_change`、`thinking_level_change`、`usage`、
  `compaction`、`context_edit`、`branch_summary`、`custom`、`custom_message`、
  `label`、`session_info`。
- 全部读写通过 SessionManager 公开方法，不自行改 entry 结构。

### 3.3 `nexus.session` 元数据

创建会话时追加：

```json
{
  "type": "custom",
  "customType": "nexus.session",
  "id": "8hex",
  "parentId": null,
  "timestamp": "2026-11-26T10:00:00.000Z",
  "data": {
    "agent": "default",
    "owner": "user-123",
    "agentProfileHash": "sha256:...",
    "promptTemplate": "default-assistant",
    "promptHash": "sha256:...",
    "skills": ["pdf-tools"],
    "tools": ["http.echo", "mcp__docs__search"],
    "mcpServers": ["docs"],
    "fileRoot": "workspace",
    "fileRootPath": "/srv/nexus/workspace",
    "fileAccess": "read_write",
    "allowDelete": false
  }
}
```

- `owner` 由 Shell BFF 从已认证用户注入。
- `agentProfileHash` 标识创建会话时的 AgentProfile 生效集合；之后 AgentProfile 变更不影响已有会话。
- 工具/MCP 名称集合是快照；具体实现按名称从当前全局配置解析，定义删除则工具不可用。
- FileRoot 路径与权限是**创建时快照**；后续配置变更不影响已有会话。
- 元数据 entry 不参与 LLM 上下文。

### 3.3.1 `nexus.memory.state` 记忆状态

每次成功整理记忆后追加：

```json
{
  "type": "custom",
  "customType": "nexus.memory.state",
  "data": {
    "turnBaseline": 12,
    "aboveThreshold": true,
    "lastConsolidatedAt": "2026-12-02T08:00:00.000Z"
  }
}
```

- `turnBaseline`：整理时的 user 消息**绝对计数**，用绝对值避免 compaction 后重复计数。
- `aboveThreshold`：上次整理时是否处于上下文超阈值区间，用于抑制重复整理。
- 该 entry 不参与 LLM 上下文。

### 3.3.2 compaction entry

长会话达到压缩阈值时，由 pi compaction 追加 `compaction` entry：

```json
{
  "type": "compaction",
  "summary": "...",
  "firstKeptEntryId": "8hex",
  "tokensBefore": 182000,
  "fromHook": true
}
```

- 只追加，不删除原始 entry；`buildSessionContext()` 会据此重建更短的上下文。
- `fromHook=true` 表示由运行时触发而非 pi CLI 手动压缩。

### 3.4 标题

- 使用 `appendSessionInfo(name)` 写入 `session_info`。
- 不另建标题字段或索引表。

## 4. 会话索引

### 4.1 构建

```text
启动 / 首次列表
  → SessionManager.list(virtualCwd, sessionDir)
  → 读取每个文件的 header + nexus.session + session_info
  → 构建 Map<sessionId, SessionSummary>
  → 按文件 mtime/size 记录版本
```

`SessionSummary`：

```ts
interface SessionSummary {
  id: string;
  owner: string;
  agent: string;
  title?: string;
  messageCount: number;
  usage?: UsageSummary;
  createdAt: number;
  updatedAt: number;
  filePath: string;
  fileMtime: number;
  fileSize: number;
}
```

### 4.2 失效

- 文件 mtime 或 size 变化时重建该条索引。
- 会话删除时移除。
- 索引丢失可从 JSONL 全量重建，不丢数据。
- 不写索引文件，不写数据库。

### 4.3 列表语义

- 只返回 `owner` 匹配的会话。
- 按 `updatedAt` 降序。
- 分页使用 entry id 或时间游标。
- 缺少 `nexus.session` 的旧文件：owner 视为空，只有管理员/迁移工具可见。

### 4.4 会话隔离

隔离分两层：**租户层（物理）** 与 **用户层（逻辑）**。

| 层 | 布局 | 隔离方式 |
|----|------|----------|
| 租户 | `<root>/<tenantId>/`，缺省为 `default` | **物理隔离**：独立目录、独立 SDK 实例 |
| 用户（会话） | 租户内所有用户共用 `<tenantId>/sessions` | **逻辑隔离**：JSONL 内 `nexus.session.owner` 字段比对 |
| 用户（记忆） | `<tenantId>/memory/<agent>/<owner>.md` | **物理隔离**：按路径分片 |
| 文件工具 | `<tenantId>/workspace` 或 `FileRoot.path` | **仅租户隔离**：同一租户内所有用户共享 |

- 租户之间不会串：每个租户由独立 `NexusAi` 实例持有独立 `SessionStore`，
  磁盘目录也不同。**无需修改 pi `SessionManager` 的加载逻辑。**
- 同一租户内会话文件平铺，是 pi `list(cwd, sessionDir)` 需要单目录扫描的约束。
- 文件工具根来自 `AgentProfile.fileRoot`，与会话 `owner` 无关。
  同一租户内两个用户使用同一个 Agent 时，`file_read` / `file_write` 落在**同一目录**，
  互相可见、可改。若需用户级文件隔离，应配置多个 FileRoot 并绑定不同 Agent。

强制校验点（缺一不可）：

| 操作 | 校验位置 |
|------|----------|
| `getSession` / `listMessages` / `deleteSession` / `run` | `SessionStore.find(id, owner)` |
| `listSessions` | `SessionStore.list(owner)` |
| 记忆读写 | `MemoryStore.pathOf(agent, owner)` |

约束与现状风险：

- `owner` 是**纯字符串**，区分大小写与首尾空白；`alice`、`Alice`、`alice ` 是三个不同用户。
- `owner` 由宿主注入，SDK 不解析 token。Shell BFF 目前取自 cookie 的 `login` 值，
  **未验签**——伪造该 cookie 即可切换 owner。上线前必须改为从 access token 解出真实主体。
- 同名用户**跨租户不会串**：租户层已经是物理隔离，各自独立目录与实例。
  因此 `owner` 不需要再拼租户前缀。
- 会话文件在**租户内**平铺，意味着任何能直接读该租户 `sessions/` 目录的进程可读到
  该租户全部会话；跨租户读不到。目录权限与部署隔离由宿主负责。
- **pi 在出现 user 消息前不落盘**：`createSession` 后立刻 `listSessions` 看不到该会话，
  属预期行为，不是隔离失效。

## 5. 用量

- 以 assistant message 的 `usage` 与 `usage` entry 为准。
- 进程内按会话累计，提供列表/详情展示。
- 不落库；重启后重新扫描 JSONL 计算。
- 成本字段按 provider 返回或 pi-ai 目录价格。

## 6. 删除

- SDK `deleteSession(id, owner)`：owner 校验后删除对应 JSONL。
- 删除前若存在运行中的 run：先 abort，再删除。
- 物理删除文件；V1 不提供会话回收站。
- 文件操作软删除的 trash 与会话删除无关。

## 7. 审计

### 7.1 位置

```text
<tenantDir>/audit/file-ops-YYYYMMDD.jsonl
```

### 7.2 记录

```json
{
  "ts": "2026-11-26T10:00:00.000Z",
  "sessionId": "01J...",
  "runId": "01J...",
  "agent": "default",
  "root": "workspace",
  "op": "file_write",
  "path": "reports/week.md",
  "bytesIn": 1200,
  "bytesOut": 0,
  "result": "ok",
  "errorCode": null
}
```

- 拒绝与失败也记录，`result=denied|error`。
- 不记录文件内容、密钥、绝对路径（只记录相对路径）。
- 查询时按日期流式读取；不建审计表。
- 保留策略由部署方按文件清理。

## 8. Run 状态

```ts
interface RunState {
  runId: string;
  sessionId: string;
  owner: string;
  status: "running" | "succeeded" | "aborted" | "failed";
  startedAt: number;
  finishedAt?: number;
  usage?: UsageSummary;
  error?: { code: string; message: string };
}
```

- 仅内存 Map；进程重启后不恢复未完成 run。
- 已产生的消息仍在 JSONL，重启后可继续会话。
- SDK `getRun(runId)` 只对当前进程有效；未找到表示不存在或已重启。

## 9. 并发

- 单 Node 进程；SessionManager 单写入者。
- 同一会话最多一个 run；不同会话可并行（受 `maxConcurrentRuns` 限制）。
- 同一 JSONL 的 append 由 SessionManager 串行化。
- 会话删除与 run 并发：删除前 abort，并等待 run 结束。
- 文件操作按 FileRoot 加进程内互斥。

## 10. 故障与恢复

| 场景 | 处理 |
|------|------|
| JSONL 行损坏 | 跳过坏行并记录；会话仍可打开到最后有效 entry |
| 文件被外部删除 | `find` 返回空；SDK 调用返回 `session_not_found` |
| 磁盘写满 | 抛错；不破坏已有文件 |
| 进程崩溃 | 未完成 run 丢失；已 append 的消息保留 |
| 配置变更 | 无内置重载；重启进程或重建 SDK 实例，不影响已有 JSONL |
| 会话目录不可写 | `createNexusAi` / `SessionStore` 初始化失败 |

## 11. 迁移

- 会话版本由 SessionManager 自动迁移（v1/v2 → v3）。
- 不引入自定义数据库迁移。
- `nexus.session` 缺失时按旧会话处理，不阻断读取。
- 未来增加租户/工作区字段时，写入新的 custom entry，不修改 header。

## 12. 测试要点

- 创建 → 发送 → 重开 JSONL，上下文一致。
- owner 过滤；跨用户读取 404。
- 跨用户 `getSession` / `listMessages` / `deleteSession` / `run` 全部拒绝（已覆盖）。
- 缓存命中时与从 JSONL 重开时都校验 `owner`（已覆盖）。
- `listSessions` 只返回本人会话（已覆盖）。
- 记忆按 `(agent, owner)` 分片，跨用户不泄漏（已覆盖）。
- 索引缓存失效与重建。
- 删除会话清理索引与 run。
- 审计字段完整，拒绝也记录。
- 进程重启后 run 404、会话可继续。
- 无 SQLite 文件产生。
