# innospots-nexus-ai

AI 能力的父模块，聚合：

| 子模块 | 形态 | 职责 |
|--------|------|------|
| `innospots-nexus-ai-runtime` | **SDK npm 包**（非 Maven 模块） | Agent、会话、模型、工具、MCP 客户端 |
| `innospots-nexus-ai-mcp` | Maven jar | 把显式标注的 REST endpoint 暴露为 MCP tools |

`innospots-nexus-ai` 本身 `packaging=pom`，不产出 jar。

## 形态

- **不再有独立 AI 服务**：不启动 Node 进程、不监听端口、不提供 CLI/supervisor。
- SDK 由 **Shell 的 BFF**（`innospots-nexus-ui/ui-platform/ui-platform-shell/src/backend`）引入，
  AI 接口由 Shell 统一对外提供。
- Shell BFF 负责认证、授权、路由与 SSE；SDK 只负责 Agent、会话、模型、工具与 MCP 客户端。
- 原来的 `innospots-nexus-ai-proxy` 已移除。

## SDK 使用

```ts
import { createNexusAi } from "@innospots/nexus-ai-runtime";

const ai = await createNexusAi({
  dataDir: "/srv/nexus-ai",
  configDir: "/etc/nexus-ai",
});

const agents = ai.listAgents();
const session = ai.createSession({ agent: "default", owner: "user-1" });

await ai.run({
  sessionId: session.id,
  owner: "user-1",
  input: "帮我汇总本周告警",
  onEvent: (event) => {
    // 由 Shell BFF 转成 SSE
  },
});

await ai.close();
```

SDK 不负责鉴权。宿主必须在调用前完成登录与权限校验。

## Shell BFF 引用示例

参考实现位于：

```text
innospots-nexus-ui/ui-platform/ui-platform-shell/src/backend/ai/
├── config.ts        # dataDir / configDir
├── runtime.ts       # createNexusAi 单例
├── access.ts        # matchedUrls + page-access 校验
└── http.ts          # JSON / SSE 响应
```

对应路由：

```text
GET    /api/ai/agents
POST   /api/ai/sessions
GET    /api/ai/sessions
GET    /api/ai/sessions/:id
DELETE /api/ai/sessions/:id
GET    /api/ai/sessions/:id/messages
POST   /api/ai/sessions/:id/messages
GET    /api/ai/runs/:id
POST   /api/ai/runs/:id/cancel
GET    /api/ai/memory?agent=:name
DELETE /api/ai/memory?agent=:name
```

鉴权流程：

```text
Shell session / access token
  → 读取 /api/public/module-matched-urls
  → 用 matchedUrls 匹配请求 URL
  → 调用 /api/public/page-access/verify 校验模块 grant
  → 通过后调用 NexusAi SDK
```

## MCP Server

`innospots-nexus-ai-mcp` 把**显式标注 `@McpTool`** 的 REST endpoint 暴露为 MCP tools：

- 注解位于 `innospots-nexus-console` 的 `com.innospots.nexus.console.mcp`；
- 与 console/API 同 JVM，进程内分发；
- 双层授权；schema 直接读取 Java 注解与类型；
- 协议基线 `2025-11-25`，`2026-07-28` 作为后续模式。

详见 [docs/mcp-server-design.md](docs/mcp-server-design.md)。

### 调用方式：只有一个端点

MCP 的 Streamable HTTP 传输规定整个 Server 只暴露一个端点，**所有能力都是 JSON-RPC
method，不是 URL**。因此不存在 `GET /mcp/tools` 之类按资源划分的接口：

| 方法 | HTTP | 说明 |
|------|------|------|
| `initialize` | `POST /mcp` | 协商协议版本，返回 `capabilities.tools` |
| `notifications/initialized` | `POST /mcp` | 通知，返回 `202` |
| `ping` | `POST /mcp` | 健康探测 |
| `tools/list` | `POST /mcp` | **获取工具及其 schema**；可用 `params.modules` 按模块筛选 |
| `tools/call` | `POST /mcp` | 调用工具 |
| `GET /mcp` / `DELETE /mcp` | — | 恒返回 `405`（不提供 SSE 流与会话） |

请求头：

| 头 | 必需 | 说明 |
|----|------|------|
| `Authorization` | 是 | Bearer token，经 console 鉴权解析为 `AuthorizationSubject` |
| `MCP-Protocol-Version` | 否 | 存在时校验，取值见 `McpProtocolVersion.SUPPORTED`；缺失时按兼容处理 |
| `Content-Type` | 是 | `application/json` |

### 完整调用序列

```bash
# 1. 握手
curl -sS -X POST https://nexus.example.com/mcp \
  -H 'Authorization: Bearer <token>' \
  -H 'Content-Type: application/json' \
  -H 'MCP-Protocol-Version: 2025-11-25' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize",
       "params":{"protocolVersion":"2025-11-25","capabilities":{}}}'
```

```json
{"jsonrpc":"2.0","id":1,"result":{
  "protocolVersion":"2025-11-25",
  "capabilities":{"tools":{}},
  "serverInfo":{"name":"nexus-mcp","version":"0.1.0-SNAPSHOT"},
  "instructions":"Nexus platform tools. Only call tools you are authorized to use."
}}
```

```bash
# 2. 获取工具与 schema（结果已按当前调用者的授权过滤）
curl -sS -X POST https://nexus.example.com/mcp \
  -H 'Authorization: Bearer <token>' \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}'
```

```json
{"jsonrpc":"2.0","id":2,"result":{"tools":[{
  "name":"fixture_greeting",
  "title":"Fixture greeting",
  "description":"Returns a greeting for the given name.",
  "inputSchema":{
    "type":"object",
    "properties":{"name":{"type":"string","description":"Display name"}},
    "required":["name"],
    "additionalProperties":false
  },
  "outputSchema":{"type":"object","properties":{"message":{"type":"string"}}},
  "annotations":{"readOnlyHint":true,"destructiveHint":false,"idempotentHint":true}
}]}}
```

```bash
# 3. 调用工具
curl -sS -X POST https://nexus.example.com/mcp \
  -H 'Authorization: Bearer <token>' \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call",
       "params":{"name":"fixture_greeting","arguments":{"name":"Ada"}}}'
```

```json
{"jsonrpc":"2.0","id":3,"result":{
  "content":[{"type":"text","text":"{\"message\":\"hello Ada\"}"}],
  "structuredContent":{"message":"hello Ada"},
  "isError":false
}}
```

### 错误形态

协议层错误走 JSON-RPC `error`：

| 码 | 场景 |
|----|------|
| `-32700` | JSON 解析失败、请求体为空 |
| `-32600` | JSON-RPC 结构不合法、请求体超出 `limits.request-bytes` |
| `-32601` | 未实现的 method |
| `-32602` | 未知 tool、入参校验失败 |
| `-32603` | Server 关闭（`enabled=false`） |
| `-32022` | `MCP-Protocol-Version` 不受支持 |

业务失败不占用错误码，返回 `result.isError=true` 并在 `content` 里带原因文本；HTTP 状态仍为 `200`。

### schema 从哪来

启动期一次性生成，运行期只返回快照：

```text
EndpointGrantManager.allModuleCatalogs()          按 @EndpointModule 聚合候选 endpoint
  → McpToolCatalogAssembler.assemble()            找 @McpTool、过 allowlist/排除项
  → McpAnnotationSchemaBuilder.inputSchema()      反射方法参数 + DTO + OpenAPI 注解
  → McpAnnotationSchemaBuilder.outputSchema()     解包 R<T>，无法解析时 warn 并省略
  → McpToolCatalog                                不可变快照，按 tool 名排序
```

直接读注解与 Java 类型，**不解析构建期 `META-INF/nexus-openapi/*.yaml`**。

### 按模块加载

模块键来自 `@EndpointModule#value()`（与 console@2 MODULE 的 `moduleKey` 一致）。
可以通过 `tools/list` 的 `params.modules` 服务端过滤，也可以走 catalog API 进程内读取。

#### 协议层：`tools/list` 的 `modules` 参数

这是本 Server 的**可选扩展**，不属于 MCP 规范：`params` 缺省 `modules` 时行为与标准
完全一致；标准客户端传了也不会报错（它们本来就不传），只是忽略这个字段而已。

```json
{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}
```

```json
{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{"modules":["role","user"]}}
```

行为约定：

| 输入 | 结果 |
|------|------|
| 无 `modules` / `null` | 全部可见 tool（标准行为） |
| `"modules": []` | 全部可见 tool（等价于不筛选） |
| `"modules": ["role"]` | 仅 `role` 模块的可见 tool |
| `"modules": ["role","user"]` | 两个模块的并集 |
| `"modules": "role"` | 单值字符串，等价于单元素数组 |
| `"modules": ["nope"]` | 空数组 `tools: []`，不报错 |

- 匹配 `@EndpointModule#value()`，**不匹配** `domain()`；忽略大小写与首尾空白。
- 领域筛选**不绕过鉴权**：仍是先按调用者授权过滤，再按模块筛选。
- 响应体不新增 `moduleKey` 字段，保持标准 `tools/list` 结构。

```bash
curl -sS -X POST https://nexus.example.com/mcp \
  -H 'Authorization: Bearer <token>' \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{"modules":["role"]}}'
```

#### 进程内：catalog 分组

```java
McpServer server = McpServer.create(manager, config, authorizer, operations, objectMapper);

// 全量，按模块分组（不做准入过滤）
Map<String, List<McpToolBinding>> byModule = server.catalog().byModule();

// 当前调用者可见，按模块分组
Map<String, List<McpToolBinding>> visible =
        server.catalog().visibleByModule(accessContext);

// 只要指定模块
List<McpToolBinding> roleTools = server.catalog()
        .visibleTo(accessContext, McpToolModuleSelector.of(List.of("role", "user")));
```

`McpToolModuleSelector.ALL` 表示不筛选；模块键同样忽略大小写。

按模块控制**暴露给模型的工具集**，规范内的做法是 Agent 侧 allowlist：

```java
// 暴露全部已标注工具
new McpToolSelection(false, Set.of(), Set.of(), Set.of(), false);

// 只暴露 role、user 两个模块下的指定工具
new McpToolSelection(true, Set.of("role_list", "user_get"), Set.of(), Set.of(), false);
```

注意 `McpToolSelection.defaults()` 是 `allowlistEnabled=true` + `include` 为空，
**默认一个工具都不暴露**，必须显式配置。

工具命名建议 `<module>_<resource>_<action>`（如 `permission_grant_role_get`），
客户端也可按前缀做二次分组。

### 宿主装配要求

`McpServer` 不绑定 Spring/Quarkus，需要宿主自己接线：

```java
McpServer server = McpServer.create(
        endpointGrantManager,   // 必须已完成全部 @EndpointModule 资源注册
        McpServerConfig.defaults(),
        new McpToolAuthorizer(consoleResourcePermissionAuthorizer),
        operationRegistry,      // 每个 tool 名都要有对应实现，否则 tools/call 报 "not wired"
        objectMapper);

// 注册为 JAX-RS 资源 Bean
McpEndpoint endpoint = server.endpoint(authorizationSubjectResolver);
```

三点必须满足：

1. `EndpointGrantManager` 的资源注册要**先于** `McpServer.create(...)`，否则目录为空。
2. `McpOperationRegistry` 必须为每个已暴露 tool 注册实现，否则 `tools/call` 返回
   `Tool is not wired`。
3. `McpEndpoint` 要注册进 Jersey `ResourceConfig`，`AuthorizationSubjectResolver`
   由宿主提供。

## 构建

```bash
# SDK
cd innospots-nexus-ai-runtime
pnpm install --frozen-lockfile
pnpm typecheck
pnpm test
pnpm build

# MCP
mvn -pl innospots-nexus-ai/innospots-nexus-ai-mcp -am test
```

## 边界

- 文件工具仅限登记根内；不提供 shell、代码执行或任意路径访问。
- MCP 客户端仅支持 HTTP/SSE 传输。
- 不引入 SQLite 或关系型数据库。
- 运行期不联网安装依赖；Node ≥ 22.19。
- 记忆跟随 Agent，键为 `(agent, owner)`；只存阶段化摘要结论，不存消息原文。
- 长会话用 pi compaction 压缩，与记忆是两套独立机制。
