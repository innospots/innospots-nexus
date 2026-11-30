# Nexus MCP Server 设计

## 1. 文档定位

- 状态：草案（待评审）
- 日期：2026-11-26
- 归属：`com.innospots:innospots-nexus-ai-mcp`
- 父模块：`com.innospots:innospots-nexus-ai`（aggregator，`packaging=pom`）
- 关联：[AGENTS.md](../../AGENTS.md)、[ai-runtime-design.md](ai-runtime-design.md)、
  [java-module-design.md](java-module-design.md)
- 上位约束：以 `AGENTS.md` 为准；本文不改变 AI SDK 契约

本文定义：如何把**显式标注**的 Jakarta REST endpoint 暴露为 MCP tools，并在与
console/API **同一 JVM** 内完成进程内调用，不经过 HTTP loopback。

> 本文是在一轮 `grill-me` 之后修订的版本；已确认的决策见 §3，仍未闭合的问题见 §16。

## 1.1 实现状态（2026-11-30）

| 能力 | 状态 |
|------|------|
| console `@McpTool` 注解 | 已实现 |
| `EndpointGrantManager.resolveMethod` | 已实现 |
| `McpToolCatalog` / `Assembler` | 已实现 |
| 注解/类型 schema（`inputSchema` / `outputSchema`） | 已实现 |
| `McpEndpoint`：`initialize` / `tools/list` / `tools/call`（`2025-11-25`） | 已实现 |
| `McpToolAuthorizer`（复用 console authorizer） | 已实现 |
| `McpOperationRegistry` 进程内调用 | 已实现 |
| `tools/list` 的 `modules` 模块筛选扩展（见 §8.9） | 已实现 |
| `McpToolCatalog` 按模块分组（`byModule` / `visibleByModule`） | 已实现 |
| `McpEndpointTest` / `McpProtocolServiceTest` / schema/catalog tests | 已实现 |
| `2026-07-28` 无状态模式 | 计划（P2） |
| 工具访问审计 / 限流 / 并发 / 超时执行 | 计划（P2） |
| `mcp.access` catalog 资源 | 计划（P2，当前 `/mcp` 用 `ignorePermission=true`） |
| `McpStatusCode` / metrics | 计划（P2） |
| Spring/Quarkus 属性绑定与示例装配 | 计划（当前由宿主手动构造 `McpServerConfig`） |
| 配置重载 / catalog 热替换 | 计划（当前启动期构建） |

因此：**协议与调用主链路已对齐代码；P2 项在文档中已显式标记，不应当作已实现能力。**

## 2. 背景与目标

### 2.1 现状

- 仓库只有 **MCP 客户端**：`innospots-nexus-ai-runtime/src/tool/mcp.ts` 通过
  `@earendil-works/pi-mcp` 连接远程 MCP Server，配置见
  `innospots-nexus-ai-runtime/config/conf.d/50-mcp.yaml`。
- REST 契约已有统一元数据：
  - `@EndpointGrant`：授权、审计、跳过策略；
  - `@EndpointModule`：模块与领域归属；
  - `EndpointGrantManager`：启动时汇总 `EndpointGrantDescriptor`；
  - 端点参数与 DTO 已有 MicroProfile OpenAPI 注解。
- 目前没有任何“把 REST 暴露为 MCP Server”的实现。

### 2.2 目标

1. 将**显式标注 `@McpTool`** 的 endpoint 暴露为 MCP tools；未标注的 endpoint 永不暴露。
2. MCP Server 与 console/API 同 JVM 部署，业务调用走**进程内分发**，不拼 URL、不走 loopback HTTP。
3. 工具发现复用 `EndpointGrantManager`；schema 直接读取 Java 注解与类型，不依赖构建期 OpenAPI 文件。
4. 授权分两层：外层做 tool 准入与可见性，内层 endpoint 过滤器做权威判定；不因为 MCP 而放宽 REST 安全。
5. 复用 console 的 Bearer 鉴权、`@EndpointGrant`、资源授权、审计与异常映射。
6. 对外只暴露一个 `POST /mcp`；协议以 pi agent 可用的 **`2025-11-25`** 为基线，`2026-07-28` 作为后续模式。
7. 外部 MCP Client（含 pi agent）只配置一个 MCP Server URL，不感知具体 REST 地址。
8. MCP 模块本身**零框架依赖**；Servlet/Jersey/Spring/Quarkus 只出现在宿主适配层。

### 2.3 非目标

| 排除项 | 原因 |
|--------|------|
| 自动暴露全部 `@EndpointGrant` | 暴露面不可控，风险高 |
| stdio 传输 | 本期只做 HTTP；stdio 需要进程白名单，后续单独评审 |
| 配置维护 API | 工具启用只读配置，不提供 CRUD |
| 文件上传/下载、multipart、业务 SSE 流 | 不适合同步 tool 调用 |
| 独立数据库/新持久化 | 工具目录是启动期内存快照 |
| 在 MCP 层重新定义 REST DTO | 复用现有 endpoint 与 DTO |
| 绕过内层认证/授权 | 见 §10，明确禁止 |
| 固定工具数量 | 这是框架，工具数量由标注与配置决定 |

## 3. 关键决策

| 编号 | 决策点 | 结论 |
|------|--------|------|
| D1 | 部署形态 | 与 console/API 同 JVM |
| D2 | 调用方式 | 进程内分发，无 URL/loopback |
| D3 | 暴露标记 | console 中的独立 `@McpTool`，不修改 `@EndpointGrant` |
| D4 | 启用模型 | 注解 + 配置 allowlist；allowlist 可开关，关闭时使用全部 `@McpTool`；未标注永不暴露 |
| D5 | 授权模型 | 外层 tool 准入 + 内层 endpoint 权威判定 |
| D6 | 配置语义 | 配置控制“是否暴露”，不控制“谁有权限” |
| D7 | Schema 来源 | 直接读注解与 Java 类型；不使用构建期 OpenAPI YAML；无法解析时 warn 并要求手动声明 |
| D8 | 协议基线 | `2025-11-25`（pi-mcp 1.6.1 最高支持）；`2026-07-28` 作为后续模式 |
| D9 | 模块归属 | `innospots-nexus-ai-mcp`，父模块 `innospots-nexus-ai` |
| D10 | 框架依赖 | mcp 模块零框架依赖；默认用具体 `McpOperationRegistry`，不提前抽象端口 |
| D11 | 按模块加载 | 模块键取自 `@EndpointModule#value()`；通过 `tools/list` 的可选 `params.modules` 扩展与 catalog 分组 API 实现，不改标准响应结构 |

## 4. 总体架构

```text
┌──────────────────────────── 同一 JVM ────────────────────────────┐
│                                                                  │
│  MCP Client（pi agent / IDE / 其他 Agent）                        │
│        │  POST /mcp   Authorization: Bearer <console-token>      │
│        ▼                                                         │
│  McpEndpoint（Jakarta REST）                                     │
│   ├─ ConsoleRequestContextFilter  requestId / RequestScope        │
│   ├─ ConsoleAuthenticationFilter  Bearer → SessionContext         │
│   └─ McpProtocolService                                          │
│         ├─ initialize / tools/list / tools/call                  │
│         ├─ McpToolCatalog + McpToolAuthorizer + 入参校验          │
│         └─ McpOperationRegistry                                  │
│               │  按 tool 名调用宿主注册的实现                      │
│               ▼                                                  │
│  Service / DAO（业务实现）                                        │
│                                                                  │
│  McpToolCatalog  ← EndpointGrantManager + @McpTool + 注解/类型     │
└──────────────────────────────────────────────────────────────────┘
```

关键边界：

- 外部到 Java：一次 HTTP（`/mcp`），正常网络调用。
- Java 内部 MCP 到 REST：进程内分发，**没有第二个 URL**。
- 工具目录是启动期不可变快照；配置变更通过重载重建。

## 5. 模块与包结构

### 5.1 Maven 结构

```text
innospots-nexus-ai/                      # parent，packaging=pom
├── pom.xml
├── docs/                                # 设计文档
├── innospots-nexus-ai-runtime/          # SDK npm 包（非 Maven 模块）
│   ├── package.json                     # @innospots/nexus-ai-runtime
│   ├── pnpm-lock.yaml
│   └── src/
└── innospots-nexus-ai-mcp/              # jar：MCP Server
    ├── pom.xml
    └── src/
```

依赖方向：

```text
base → core → console
                 └── innospots-nexus-ai-mcp
```

- `innospots-nexus-ai` 只做聚合，不产出 jar。
- `innospots-nexus-ai-mcp` 依赖 `console`，因此可以使用 `@EndpointGrant`、鉴权、授权与审计。
- `innospots-nexus-ai-runtime` 是 npm SDK，不参与 Maven 依赖方向。
- AI 接口由 Shell BFF 调用 SDK 提供；不存在 `ai-proxy` 模块。

### 5.2 包结构

```text
com.innospots.nexus.ai.mcp
├── McpServer                 组装入口
├── endpoint/
│   └── McpEndpoint           POST /mcp、GET/DELETE 405
├── protocol/
│   ├── McpProtocolVersion
│   ├── McpHeaders
│   ├── McpCallContext
│   └── McpProtocolService    initialize / tools/list / tools/call
├── tool/
│   ├── McpToolBinding
│   ├── McpToolCatalog
│   └── McpToolCatalogAssembler
├── schema/
│   ├── McpAnnotationSchemaBuilder
│   ├── McpInputValidator
│   └── McpSchemaException
├── invoke/
│   ├── McpOperationContext
│   └── McpOperationRegistry
├── config/
│   ├── McpServerConfig
│   ├── McpProtocolConfig
│   ├── McpToolSelection
│   └── McpLimits
└── security/
    ├── McpToolAccessContext
    ├── McpToolAccessDecision
    └── McpToolAuthorizer
```

console 中的暴露注解：

```text
com.innospots.nexus.console.mcp
├── McpTool
└── McpToolHint
```

### 5.3 为什么不放其他模块

| 模块 | 不适合的原因 |
|------|--------------|
| `base` | 必须 middleware-free |
| `core` | 业务中立，不应拥有对外 API surface 与 MCP 协议 |
| `console` | 只放暴露注解；协议、目录、分发运行时放 `ai-mcp` |
| `ai-runtime` | npm SDK，运行在 Shell BFF 内；不承载 Java REST/MCP 端点 |

## 6. 公共契约

### 6.1 `@McpTool`

位于 console，与 REST 契约接口同层；portal/platform 已经依赖 console，不产生新依赖。

```java
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface McpTool {

    String name();

    String title() default "";

    String description() default "";

    McpToolHint hint() default McpToolHint.AUTO;

    boolean publicAccess() default false;

    String[] hiddenParameters() default {};

    /** 手动声明输出类型；用于泛型在运行时不可解析的场景。 */
    Class<?> outputType() default Void.class;

    /** 手动提供 JSON Schema（2020-12）输出定义；优先于 outputType。 */
    String outputSchema() default "";
}
```

使用示例：

```java
public interface GrantManagementEndpoint {

    @GET
    @EndpointGrant(action = EndpointGrantAction.READ, name = "permission.grant.role.get")
    @McpTool(
            name = "permission_grant_role_get",
            title = "查询角色授权",
            description = "查询指定角色当前拥有的权限。只读，需要已知 roleId。")
    @Operation(operationId = "permissionGrantListByRole", summary = "查询角色授权")
    R<PermissionGrantReplaceRequest> getRolePermissions(@PathParam("roleId") String roleId);
}
```

### 6.2 `McpToolBinding`

```java
public record McpToolBinding(
        String name,
        String title,
        String description,
        String httpMethod,
        String pathTemplate,
        String resourceClass,
        String resourceMethod,
        ResolvedEndpointGrant grant,
        JsonNode inputSchema,
        JsonNode outputSchema,
        McpToolHint hint,
        boolean publicAccess
) {
}
```

- `pathTemplate` 只用于构造内部分发请求与文档，不是网络地址。
- `resourceClass` / `resourceMethod` 是真正的调用目标。
- `outputSchema` 为 null 时，`tools/call` 只返回文本内容。

### 6.3 `McpToolCatalog`

```java
public interface McpToolCatalog {

    Optional<McpToolBinding> find(String toolName);

    List<McpToolBinding> all();

    List<McpToolBinding> visibleTo(McpToolAccessContext context);

    // 按模块键（@EndpointModule#value()）筛选；ALL 表示不筛选
    List<McpToolBinding> visibleTo(McpToolAccessContext context, McpToolModuleSelector selector);

    // 按模块键分组，键有序；分组内仍按 tool 名排序
    Map<String, List<McpToolBinding>> byModule();

    Map<String, List<McpToolBinding>> visibleByModule(McpToolAccessContext context);

    Map<String, List<McpToolBinding>> visibleByModule(McpToolAccessContext context, McpToolModuleSelector selector);
}
```

- 不可变快照；启动期构建，配置重载时整体替换。
- `all()` 按名称稳定排序，保证 `tools/list` 顺序确定。
- 工具数量不设固定上限；由标注与配置决定。
- 带 `selector` 的重载固定为**先授权过滤、再按模块筛选**，模块参数不能绕过准入；
  详见 §8.9。

### 6.4 进程内调用

默认实现是**具体注册表**，不额外抽象接口：

```java
public final class McpOperationRegistry {

    public McpOperationRegistry register(
            String toolName,
            BiFunction<McpOperationContext, Map<String, Object>, Object> handler);

    public Optional<BiFunction<McpOperationContext, Map<String, Object>, Object>> find(String toolName);
}

public record McpOperationContext(
        String toolName,
        String authorization,
        String requestId,
        McpToolAccessContext accessContext
) {
}
```

- 工具名 → 实现的映射由宿主或业务模块注册。
- 返回对象通常是 `R<?>`；协议层负责解包与错误映射。
- `ai-mcp` 不认识 Servlet、Jersey、Spring、Quarkus。
- 若后续确实需要复用完整 JAX-RS 过滤器链，再新增 Servlet 适配器，不提前抽象端口。

### 6.5 工具准入

```java
public final class McpToolAuthorizer {

    public McpToolAccessDecision authorize(McpToolBinding binding, McpToolAccessContext context);
}
```

`McpToolAuthorizer` 是具体类，组合 console 的 `ConsoleResourcePermissionAuthorizer`；
不再单独定义接口。

```java
public record McpToolAccessContext(
        String workspaceId,
        AuthorizationSubject subject,
        boolean platformScope
) {
}

public record McpToolAccessDecision(boolean allowed, String reason) {
}
```

实现复用 `ConsoleResourcePermissionAuthorizer`，不新写一套权限规则。

## 7. 工具目录组装

### 7.1 输入

| 来源 | 用途 |
|------|------|
| `EndpointGrantManager.allModuleCatalogs()` | 候选 endpoint 的 `EndpointGrantDescriptor` |
| `@McpTool`（实现类或契约接口方法） | 是否候选、工具名、标题、描述、hint、输出类型覆盖 |
| Java 方法签名 + MicroProfile OpenAPI 注解 | `inputSchema`、`outputSchema`、参数说明 |
| `McpServerConfig` | allowlist、排除项、严格模式 |

**不再读取 `META-INF/nexus-openapi/*.yaml`。** 构建期 OpenAPI 本身也是从这些注解生成的；
运行时直接读注解与类型，避免二次解析和产物依赖。

### 7.2 发现算法

```text
for each moduleCatalog in endpointGrantManager.allModuleCatalogs()
  for each descriptor in distinct(moduleCatalog.readOnly + moduleCatalog.operable)
    method = endpointGrantManager.resolveMethod(descriptor)
    tool   = resolveMcpTool(method, descriptor.resourceClass)   // 先实现类，再契约接口
    if tool == null                      -> skip（未标注永不暴露）
    if descriptor.ignoreAuth             -> skip unless tool.publicAccess
    if descriptor.ignorePermission       -> skip unless tool.publicAccess
    if !selection.allows(tool.name)      -> skip
    if path is excluded                  -> skip
    inputSchema = buildInputSchema(method, tool)
    outputSchema = buildOutputSchema(method, tool)
    binding = new McpToolBinding(...)
    validate name / uniqueness / schema
    catalog.put(binding)
sort by name
```

说明：`EndpointGrantManager` 目前只持有 `resourceClass` / `resourceMethod` 字符串。需要新增一个最小的只读方法 `resolveMethod(EndpointGrantDescriptor)`（启动期反射解析一次并缓存），
供 `@McpTool` 查找与方法签名读取；不改变现有目录结构与授权行为。

### 7.3 启用模型

```text
未标注 @McpTool                     -> 永不暴露
标注 @McpTool + allowlist.enabled   -> 仅 include 命中的暴露
标注 @McpTool + allowlist.disabled  -> 全部标注的暴露
标注 @McpTool + exclude 命中        -> 永不暴露
```

- `allowlist.enabled=false` 不是“暴露一切”，而是“暴露全部已标注的”。
- 未标注的 endpoint 没有开关可以打开；这是硬约束。
- 不设固定工具数量上限；需要限制时由部署配置自行控制。
- 工具目录另可按 `@EndpointModule#value()` 分组（`byModule()` / `visibleByModule()`），
  并在 `tools/list` 用 `params.modules` 做请求级投影；分组不改变暴露面，见 §8.9。

### 7.4 工具命名

- 使用 `@McpTool.name`。
- 允许字符：`[A-Za-z0-9_.-]`，长度 1–128。
- 同一 Server 内唯一；冲突直接失败，不做静默改名。
- 建议：`<module>_<resource>_<action>`，例如 `permission_grant_role_get`。
  模块段取 `@EndpointModule#value()`，使命名前缀与 `params.modules` 的筛选键一致，
  便于客户端即使不传 `modules` 也能按前缀自行分组。

### 7.5 `inputSchema` 生成

来源：方法参数 + `@PathParam` / `@QueryParam` + DTO 类型 + `@Schema` / `@Parameter`。

```text
schema = { type: "object", properties: {}, required: [], additionalProperties: false }

for p in method parameters:
    if p is @Context / SecurityContext / UriInfo / HttpHeaders -> skip
    if p has @PathParam:
        add property p.name, schema from p.type + @Schema, required
    if p has @QueryParam:
        add property p.name, schema from p.type + @Schema, required if annotation/required
    if p is unannotated body:
        bodySchema = objectSchema(p.type)     // 反射 + @Schema + Jackson 注解
        merge bodySchema.properties into schema
        merge bodySchema.required
```

规则：

- 属性说明优先 `@Schema.description`，其次 `@Parameter.description`。
- `@Schema(required=true)`、`@Parameter(required=true)` 与 `@PathParam` 都进入 `required`。
- `@McpTool.hiddenParameters` 中的参数不输出。
- `tenantId`、`operatorId`、`userId` 等由身份推导的参数应隐藏。
- `@Schema(enumeration)` 转成 `enum`。
- 嵌套 DTO 递归展开；循环引用直接报错，要求作者提供扁平 DTO 或显式 schema。
- `inputSchema` 无法生成时，工具启动失败（MCP 要求 `inputSchema` 必须是有效 object schema）。

### 7.6 `outputSchema` 生成

```text
returnType = method.genericReturnType
if @McpTool.outputSchema 非空      -> 直接使用
else if @McpTool.outputType != Void -> 使用 outputType
else if returnType 是 R<T>         -> 解包 T
else                               -> 使用 returnType

if T 是 TypeVariable / Object / 无法解析:
    WARN "MCP tool [name] output type unresolved; declare @McpTool.outputType or outputSchema"
    outputSchema = null
```

- `outputSchema` 只描述业务数据，不包含 `R.success` / `code` / `message` / `display`。
- `outputSchema` 为 null 时，`tools/call` 仍返回文本内容，但不返回 `structuredContent`。
- WARN 日志必须包含工具名与端点的 `resourceClass#resourceMethod`，便于定位。
- 严格模式下可将 warn 升级为启动失败（配置 `strict-output-schema=true`）；默认只 warn。

### 7.7 缓存与刷新

- 目录在启动完成前构建；构建失败时 `/mcp` 返回 `503 catalog_invalid`。
- 配置重载：重新构建 `McpToolCatalog`，旧快照继续服务直到新快照就绪。
- endpoint 元数据本身不热更新；新增 endpoint 需要重启。

## 8. 协议实现

### 8.1 基线版本

`@earendil-works/pi-mcp@1.6.1`：

- `LATEST_PROTOCOL_VERSION = "2025-11-25"`
- 支持 `2025-11-25`、`2025-06-18`、`2025-03-26`、`2024-11-05`
- 使用 `initialize` + `Mcp-Session-Id` + GET SSE + `DELETE`
- **不支持** `2026-07-28` 的 `server/discover` 与无状态模型

因此：

| 阶段 | 协议 | 说明 |
|------|------|------|
| P1 | `2025-11-25` | 先保证 pi agent 可用 |
| P2 | `2026-07-28` | 增加无状态模式，供新客户端使用 |

两种模式共用工具目录、授权与分发；协议层只做适配。

### 8.2 `2025-11-25` 传输

- 单一端点：`POST /mcp`。
- `initialize`：
  - 请求：`protocolVersion`、`capabilities`、`clientInfo`
  - 响应：`protocolVersion`（协商为 `2025-11-25`）、`capabilities.tools`、`serverInfo`
  - 可返回 `Mcp-Session-Id`；服务端不需要保存会话状态，可返回随机 opaque id
- `notifications/initialized`：返回 `202`。
- `tools/list` / `tools/call`：见 §8.4。
- `GET /mcp`：返回 `405`；pi-mcp 会把它当作“无 GET 流”。
- `DELETE /mcp`：返回 `405`（不签发会话）。若未来签发 `Mcp-Session-Id`，再返回 `204`。
- `MCP-Protocol-Version`：请求存在时校验；缺失时按 `2025-03-26` 兼容处理。

### 8.3 `2026-07-28` 模式（P2）

- `server/discover`，每请求 `_meta`，无 `initialize`、无 session。
- `Mcp-Method` / `Mcp-Name` 头与 body 校验；不一致返回 `400` + `-32020`。
- `resultType: "complete"` / `"input_required"`。
- `GET` / `DELETE /mcp` 返回 `405`。
- 详细差异见 §8.7。

### 8.4 `tools/list` 与 `tools/call`

`tools/list` 响应（基线）：

```json
{
  "jsonrpc": "2.0",
  "id": 1,
  "result": {
    "tools": [
      {
        "name": "permission_grant_role_get",
        "title": "查询角色授权",
        "description": "查询指定角色当前拥有的权限。只读，需要已知 roleId。",
        "inputSchema": {
          "type": "object",
          "properties": {
            "roleId": { "type": "string", "description": "角色 ID" }
          },
          "required": ["roleId"],
          "additionalProperties": false
        },
        "outputSchema": {
          "type": "object",
          "properties": {
            "roleId": { "type": "string" },
            "grants": { "type": "array", "items": { "type": "string" } }
          }
        },
        "annotations": {
          "readOnlyHint": true,
          "destructiveHint": false,
          "idempotentHint": true
        }
      }
    ]
  }
}
```

`tools/call` 成功：

```json
{
  "jsonrpc": "2.0",
  "id": 2,
  "result": {
    "content": [
      { "type": "text", "text": "{\"roleId\":\"r1\",\"grants\":[]}" }
    ],
    "structuredContent": { "roleId": "r1", "grants": [] },
    "isError": false
  }
}
```

`tools/call` 业务失败：

```json
{
  "jsonrpc": "2.0",
  "id": 3,
  "result": {
    "content": [
      { "type": "text", "text": "角色不存在或无权访问" }
    ],
    "isError": true
  }
}
```

### 8.5 工具名解析

- **基线 `2025-11-25`**：没有 `Mcp-Name` 头。`McpProtocolService` 必须读取 body
  的 `params.name`。
  - 在协议过滤器阶段缓存 body（上限 `request-bytes`），后续 dispatcher 复用同一份字节。
  - 不能依赖 `@EndpointGrant` 的路径匹配来反推 tool。
- **`2026-07-28`**：优先读 `Mcp-Name` 头，再与 body 的 `params.name` 校验。

### 8.6 错误码

基线 `2025-11-25` 使用标准 JSON-RPC 错误码：

| 码 | 场景 |
|----|------|
| `-32700` | JSON 不合法 |
| `-32600` | JSON-RPC 结构不合法 |
| `-32601` | 未实现的方法 |
| `-32602` | 未知 tool、参数校验失败 |
| `-32603` | 服务端故障 |

业务失败用 `isError: true`，不占用 JSON-RPC 错误码。

`2026-07-28` 额外支持：

| 码 | 场景 |
|----|------|
| `-32020` | header 与 body 不一致 |
| `-32021` | 缺少必需客户端能力 |
| `-32022` | 协议版本不支持 |

### 8.7 版本兼容矩阵

| 能力 | `2025-11-25` | `2026-07-28` |
|------|--------------|--------------|
| 握手 | `initialize` | `server/discover` |
| 协议元数据 | 握手一次 | 每请求 `_meta` |
| 会话 | 可选 `Mcp-Session-Id` | 无 |
| `Mcp-Method` / `Mcp-Name` | 无 | 必需 |
| `resultType` | 无 | 必需 |
| `GET` / `DELETE /mcp` | 405 / 405 | 405 / 405 |
| 工具名来源 | body `params.name` | `Mcp-Name` + body |

### 8.8 客户端视角（pi agent）

- pi agent 只配置一个 MCP Server URL，例如：

  ```yaml
  apiVersion: nexus.ai/v1
  kind: McpServer
  metadata:
    name: nexus
  spec:
    transport: http
    url: https://nexus.example.com/mcp
  ```

- `connect()` / `listTools()` / `callTool()` 由 `@earendil-works/pi-mcp` 完成。
- 客户端**不拼** `/api/d/platform/...`，也不知道工具背后的 REST 路径。
- 工具名在 runtime 内加前缀，例如 `mcp__nexus__permission_grant_role_get`。
- 当前 `innospots-nexus-ai-runtime/src/tool/mcp.ts` 已实现该模式。
- 由于客户端最高支持 `2025-11-25`，P1 必须提供该版本的 `initialize` 流程。

### 8.9 `tools/list` 的 `modules` 模块筛选扩展

MCP 规范没有“按模块加载工具”的概念，标准 `tools/list` 只接受可选 `cursor`。
但 Nexus 的工具天然按 `@EndpointModule#value()` 分模块（`role`、`user`、`dictionary`…），
需要一种方式让调用方只取某个模块的工具，而不必每次都拿全量 schema。

实现方式是**可选参数扩展**，不新增 method、不新增 URL、不改响应结构：

```json
{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{"modules":["role","user"]}}
```

#### 为什么放在 `params` 而不是新开 REST

| 方案 | 模型/Agent 可用 | 标准兼容 | 结论 |
|------|----------------|----------|------|
| 新增 `GET /mcp/tools` | 否，客户端不会去猜 URL | 破坏单端点约定 | 否决 |
| 新增 JSON-RPC method 如 `nexus/tools/list` | 仅私有客户端 | 需客户端改造 | 否决 |
| `tools/list` 的可选 `params.modules` | 是（不传即标准行为） | 标准客户端忽略未知参数 | **采纳** |

`params` 是 JSON-RPC 的开放扩展位；规范未定义 `modules`，客户端不传时行为与标准
完全一致，传了则退化到“筛选后的标准响应”。响应体仍是标准 `tools/list` 结构，
**不额外注入 `moduleKey` 字段**。

#### 行为约定

| 输入 | 结果 |
|------|------|
| 无 `modules` / `null` | 全部可见 tool（标准行为） |
| `"modules": []` | 全部可见 tool（等价于不筛选） |
| `"modules": ["role"]` | 仅 `role` 模块的可见 tool |
| `"modules": ["role","user"]` | 两个模块的并集 |
| `"modules": "role"` | 单值字符串，等价于单元素数组 |
| `"modules": ["nope"]` | `tools: []`，不报错 |
| `"modules": ["Role"]` | 忽略大小写，等同 `role` |
| `"modules": ["", "  "]` | 归一化后为空，等价于不筛选 |

- 匹配 `@EndpointModule#value()`（即 `moduleKey`），**不匹配** `domain()`；
  与 catalog 的 `byModule()` 分组键保持同一语义。
- 模块键比较忽略大小写与首尾空白；归一化后为空的值被丢弃。
- 非字符串元素（数字、对象等）被忽略，不报错。
- `modules` 不是数组也不是字符串时为不筛选，不报 `-32602`——保持“未知参数不打断标准客户端”的原则。

#### 与授权的关系

**模块筛选发生在授权过滤之后，不构成越权通道。**

```text
POST /mcp (tools/list, params.modules)
  → ConsoleAuthenticationFilter 认证
  → McpProtocolService.toolsList
       selector = parse(params.modules)        ← 解析筛选条件
       catalog.visibleTo(context, selector)    ← 内部顺序：matches → authorize
  → 返回筛选后的可见列表
```

对应实现：

```java
public List<McpToolBinding> visibleTo(McpToolAccessContext context, McpToolModuleSelector selector) {
    McpToolModuleSelector effective = selector == null ? McpToolModuleSelector.ALL : selector;
    return bindings.values().stream()
            .filter(effective::matches)
            .filter(binding -> authorizer.authorize(binding, context).allowed())
            .toList();
}
```

- 两个 `filter` 的顺序是有意的：先算模块命中（纯内存比较），再调 authorizer，
  避免对明显不匹配的 tool 发起无谓的授权调用。
- 但语义上**没有任何授权被跳过**：不在 `modules` 里的 tool 本来就不会被返回，
  在 `modules` 里的 tool 仍必须通过 `authorize`。测试
  `toolsListModuleFilterDoesNotBypassAuthorization` 锁定该行为。
- 与 D6 一致：模块参数只缩小**返回范围**，不放大**权限**。

#### 与 Agent allowlist 的分工

两者不重叠，职责不同：

| 机制 | 层级 | 作用 | 谁能改 |
|------|------|------|--------|
| `McpToolSelection.include` | 服务端启动配置 | 决定 tool **是否被构建进目录**（暴露面） | 部署方 |
| `params.modules` | 单次请求 | 决定本次**返回哪些**已进入目录的 tool | 调用方 |

即：allowlist 关闭的 tool 不因 `modules` 命中而出现；`modules` 只做结果集投影。

因此“按模块控制暴露给模型的工具集”的推荐做法仍是 **Agent 侧配置 allowlist**；
`modules` 用于减少单次 `tools/list` 的 schema 体积（工具多时省 token）与前端按模块浏览。

#### 兼容性风险

- 私有扩展一旦被外部客户端依赖，后续若迁移到 `2026-07-28` 的 `server/discover`
  语义，需要重新定义筛选入口。**当前仅作为 P1 私有扩展，不写入版本兼容矩阵。**
- 若未来标准引入工具分组/命名空间概念，优先采用标准字段，并把 `modules`
  标记为 deprecated，而不是双向兼容。
- `McpToolModuleSelector` 是本模块的选择器类型，不进入 `McpToolBinding`，
  避免把“查询条件”固化进“工具元数据”。

## 9. 调用链

### 9.1 启动期

```text
1. 宿主启动，EndpointGrantManager 注册全部 @EndpointModule 资源
2. McpToolCatalogAssembler 读取全部 moduleCatalog
3. 对每个候选读取 @McpTool、方法签名、@Schema 注解
4. 生成 inputSchema / outputSchema（无法解析输出类型时 warn）
5. 校验：name 唯一、inputSchema 合法、调用目标可解析
6. 失败 → 宿主启动失败或健康检查 DOWN；不提供运行期 503 切换
```

宿主必须在 `EndpointGrantManager` 完成资源注册**之后**再创建 `McpServer`
（例如 `SmartInitializingSingleton` 或 `ApplicationReadyEvent`），否则目录为空。

### 9.2 `tools/list`

```text
POST /mcp (tools/list)
  → ConsoleAuthenticationFilter 认证
  → McpEndpoint 解析 JSON-RPC
  → McpProtocolService.toolsList
       selector = parse(params.modules)        // 见 §8.9；缺省为 ALL
       catalog.visibleTo(context, selector)
         for each binding:
           selector.matches(binding)           // 模块键命中
           authorizer.authorize(binding, context)
  → 返回可见（且命中模块）的 tool 列表
```

### 9.3 `tools/call`

```text
POST /mcp (tools/call)
  → ConsoleAuthenticationFilter 认证
  → McpEndpoint 解析 JSON-RPC
  → McpProtocolService.toolsCall
       1. catalog.find(params.name)
       2. authorizer.authorize(binding, context)
       3. inputValidator.validate(binding.inputSchema, arguments)
       4. registry.find(toolName)
       5. handler.apply(operationContext, arguments)
       6. 结果映射
```

### 9.4 进程内分发

P1 直接使用具体的 `McpOperationRegistry`，不抽象端口：

```java
public final class McpOperationRegistry {

    public McpOperationRegistry register(
            String toolName,
            BiFunction<McpOperationContext, Map<String, Object>, Object> handler);

    public Optional<BiFunction<McpOperationContext, Map<String, Object>, Object>> find(String toolName);
}
```

`McpProtocolService.toolsCall` 的流程：

```text
toolName → catalog.find
         → authorizer.authorize
         → inputValidator.validate
         → registry.find(toolName)
         → handler.apply(operationContext, arguments)
         → 结果映射
```

- 未注册实现的工具返回 `isError=true`。
- handler 返回 `R<?>` 时由协议层解包；抛 `NexusException` 时转为 `R.from(ex)`。
- handler 内部负责调用 service，并按需复用 console 的授权与审计。
- `ai-mcp` 不依赖 Servlet、Jersey、Spring、Quarkus。

如果未来需要“自动复用完整 JAX-RS 过滤器链”，再新增 Servlet 适配器；当前不实现，也不提前抽象接口。Servlet 适配器需要 Jersey 注册 `DispatcherType.FORWARD`，Spring Boot 4.1.1 的
`spring.jersey.type=servlet` 默认只注册 `REQUEST`，接入前必须验证。

### 9.5 上下文

Operation Registry 在同一线程调用，外层 `SessionContext` / `RequestScope` 保持不变；
handler 不得清理或替换它们。若未来引入 Servlet 适配器，才需要保存/恢复
`SessionContext`、`RequestScope`、`TLC`。

### 9.6 响应与异常

| handler 结果 | MCP 结果 |
|--------------|----------|
| `R.success=true` | `content` + `structuredContent=R.data`（有 outputSchema 时） |
| `R.success=false` | `isError=true`，文本为 `R.message` |
| `NexusException` | 转为 `R.from(ex)`，再按失败映射为 `isError=true` |
| 其他 `RuntimeException` | `isError=true`，通用文案 + requestId，不返回堆栈 |
| `null` | `isError=false`，文本 `ok` |
| 未知 tool | JSON-RPC `-32602` |
| 未注册实现 | `isError=true`，`tool is not wired` |
| 入参校验失败 | `isError=true`，列出具体字段错误 |

结果序列化使用与宿主相同的 Jackson `ObjectMapper`，避免字段命名差异。

### 9.7 超时与并发

- 单 tool 超时：`nexus.ai.mcp.limits.tool-timeout-ms`（默认 10s）。
- 全局并发：`nexus.ai.mcp.limits.concurrent-calls`（默认 16），用信号量限制。
- 超时只记录并返回 `isError`；不强杀业务线程。
- 长耗时 endpoint 不纳入 MCP；需要异步时走后续 Tasks 扩展。

## 10. 安全设计

### 10.1 认证

- `/mcp` 与普通 console API 使用同一 Bearer。
- 复用 `ConsoleAuthenticationFilter`，不新增 token 类型。
- 未认证 → `401`；MCP 层不返回 tool 列表。

### 10.2 授权模型

```text
第一层（外层，快速失败 + 可见性）
  tool 存在
  tool 已启用
  caller 的 grant 命中 tool.grant
  → 决定 tools/list 是否可见、tools/call 是否放行

第二层（内层，权威判定）
  endpoint 自身的 @EndpointGrant
  ConsoleResourcePermissionFilter
  workspace / platform scope
  → 决定这次 REST 调用是否真的允许
```

两层使用同一个 `ConsoleResourcePermissionAuthorizer` 与同一套 grant 语义：

```java
AuthorizationDecision decision = authorizer.authorizeEndpoint(
        workspaceId, binding.grant(), subject);
```

`/mcp` 自身的 grant 建议：

```java
@POST
@Path("/mcp")
@EndpointGrant(
        action = EndpointGrantAction.READ,
        name = "mcp.access",
        ignorePermission = true,
        auditLog = false)
public Response handle(...) { ... }
```

- 认证仍然执行；
- 权限由 `McpProtocolService` 按 tool 判定；
- 目标态把 `mcp.access` 注册为 catalog 资源，去掉 `ignorePermission`。

### 10.3 配置不等于权限

| 配置 | 回答的问题 | 不能替代 |
|------|-----------|----------|
| `allowlist.enabled` / `include` | 这个能力是否发布 | 调用者是否有权限 |
| `exclude` | 这个能力是否禁止发布 | 授权表 |
| `public-tools` | 是否允许匿名 endpoint | 登录与租户校验 |

**任何情况下都不能仅凭配置放行 tool。**

### 10.4 拒绝规则

- 未标注 `@McpTool` 的 endpoint 永不暴露。
- `ignoreAuth=true` / `ignorePermission=true` 默认不可成为 tool。
- 必须显式 `@McpTool(publicAccess = true)` **且**配置 `public-tools` 命中，才允许。
- `/mcp` 自身、健康检查、OpenAPI、认证端点永不暴露。
- 文件下载、multipart、业务 SSE 流不暴露。

### 10.5 审计（P2 计划）

- 内层 endpoint 的 `@EndpointGrant(auditLog=true)` 仍由 console 过滤器记录真实业务操作。
- `/mcp` 端点当前 `auditLog=false`；独立的**工具访问审计**（tool/allow/耗时）尚未实现。
- 授权失败、tool 禁用、schema 校验失败也需在 P2 纳入审计。

### 10.6 限流与体积

**已实现**：请求体上限、响应截断。
**P2 计划**：单 tool 超时、全局并发、每用户每分钟调用上限。

| 限制 | 默认 | 状态 |
|------|------|------|
| 请求体 | 1 MiB | 已实现 |
| 响应体 | 256 KiB（截断） | 已实现 |
| 单 tool 超时 | 10s | 计划 |
| 全局并发 | 16 | 计划 |
| 每用户每分钟 | 60 | 计划 |

### 10.7 注入与信任

- tool 描述由服务端维护，不来自模型输入。
- endpoint 返回内容视为**不可信数据**，只作为结果返回，不参与服务端决策。
- 不执行 endpoint 返回的任何指令、URL 或脚本。
- 错误信息不回显堆栈、SQL、内部路径。

## 11. 配置

### 11.1 配置项

```yaml
nexus:
  ai:
    mcp:
      enabled: true
      protocol:
        baseline: 2025-11-25
        modern-enabled: false
      tools:
        allowlist:
          enabled: true
          include:
            - permission_grant_role_get
        exclude: []
        public-tools: []
        strict-output-schema: false
      limits:
        request-bytes: 1048576
        response-bytes: 262144
        tool-timeout-ms: 10000
        concurrent-calls: 16
        calls-per-minute: 60
```

### 11.2 配置语义

| 键 | 说明 |
|----|------|
| `tools.allowlist.enabled=true` | 只暴露 `include` 命中的 `@McpTool` |
| `tools.allowlist.enabled=false` | 暴露全部 `@McpTool`；未标注的仍不暴露 |
| `tools.exclude` | 始终排除 |
| `tools.public-tools` | 允许 `publicAccess=true` 的匿名 endpoint |
| `tools.strict-output-schema` | 输出类型无法解析时启动失败，而不是 warn |
| `protocol.modern-enabled` | 启用 `2026-07-28` 无状态模式（P2，当前未实现） |

当前 `McpServerConfig` 由宿主手动构造；上述 YAML 键尚未接入 Spring/Quarkus 属性绑定。

### 11.3 重载

当前实现为**启动期构建目录**：

- 配置变更 / endpoint 元数据变化需要重启宿主；
- 运行期 catalog 热替换、`SIGHUP` 重载为 P2 计划。

## 12. 错误与状态码（P2 计划）

`McpStatusCode` 尚未落地；当前错误以 `isError` + 文本或 JSON-RPC 错误码表达。
目标形态如下（`module = "MCP"`，沿用仓库 `StatusCode` 风格）：

| 码 | 含义 |
|----|------|
| `MCP0001` | MCP server disabled |
| `MCP0002` | catalog invalid |
| `MCP0003` | unsupported protocol version |
| `MCP0004` | tool not found |
| `MCP0005` | tool disabled |
| `MCP0006` | tool forbidden |
| `MCP0007` | tool execution failed |
| `MCP0008` | request too large |
| `MCP0009` | rate limited |
| `MCP0010` | tool timeout |

对外错误体：

```json
{
  "error": {
    "code": "tool_forbidden",
    "message": "Tool is not permitted for the current user",
    "requestId": "01J...",
    "details": {}
  }
}
```

## 13. 可观测性（P2 计划）

当前仅通过 SLF4J 输出 schema/执行 WARN；指标与结构化访问日志为 P2 目标。

- 日志字段：`requestId`、`tool`、`user`、`workspace`、`allowed`、`status`、`durationMs`、`errorCode`。
- schema 解析 WARN：
  ```text
  MCP tool [permission_grant_role_get] output type unresolved;
  set @McpTool.outputType or @McpTool.outputSchema
  (resource=...PlatformGrantManagementEndpoint#getRolePermissions)
  ```
- 指标：
  - `nexus_mcp_tool_calls_total{tool,result}`
  - `nexus_mcp_tool_duration_seconds{tool}`
  - `nexus_mcp_tool_denied_total{tool,reason}`
  - `nexus_mcp_catalog_size`
- trace：`/mcp` 与内部分发共用同一个 `X-Request-Id` / `TLC.TRACE_ID`。
- 不记录 token、完整请求体、敏感字段。

## 14. 测试策略

| 测试 | 内容 | 状态 |
|------|------|------|
| `McpToolCatalogAssemblerTest` | 注解识别、未标注拒绝、allowlist 开关、可见性过滤、按模块分组与筛选 | 已实现 |
| `McpAnnotationSchemaBuilderTest` | path/query/body、`@Schema`、`R<T>` 解包 | 已实现 |
| `McpProtocolServiceTest` | initialize/list/call、unknown tool、forbidden、structuredContent、`params.modules` 各输入形态 | 已实现 |
| `McpEndpointTest` | HTTP 入口、协议版本校验、请求体上限 | 已实现 |
| `McpSecurityTest` | `ignoreAuth` 拒绝、越权、限流、超时 | 计划 |
| 集成测试 | sample-spring-platform 上跑真实只读工具 | 计划 |

## 15. 交付阶段

| 阶段 | 内容 | 退出条件 |
|------|------|----------|
| P0 | 模块拆分与契约 | 父模块 + runtime SDK + mcp 编译通过 |
| P1 | 基线协议 + 只读工具 + Operation Registry | 协议/端点测试通过；pi agent 实际联调待执行 |
| P2 | 写工具 + 审计 + 限流 + `2026-07-28` 模式 | 审计可查，越权测试通过，新客户端可用 |
| P3 | 其他框架适配、resources/prompts | 跨框架一致 |

工具数量不在框架层限制；P1 用少量只读工具验证即可。

## 16. 风险与待决

| 编号 | 待决项 | 影响 | 建议 |
|------|--------|------|------|
| Q1 | 是否追加 Servlet 适配器 | 复用完整过滤器链 vs 框架耦合 | 当前不追加；有明确需求再评估 |
| Q2 | `mcp.access` 是否注册为 catalog 资源 | 是否需要新增授权资源 | 目标态注册；P1 用 `ignorePermission` 过渡 |
| Q3 | 输出类型解析覆盖范围 | 泛型/DTO 复杂时 warn 增多 | P1 只支持可解析类型；复杂工具用 `outputType` |
| Q4 | 工具目录是否需要租户级差异 | 多租户 | 先按用户 grant 过滤；租户级后续扩展 |
| Q5 | 是否允许 `publicAccess` 工具 | 安全 | 默认禁止；单独评审 |
| Q6 | `params.modules` 扩展是否长期保留 | 私有扩展，迁移 `2026-07-28` 时需重新定义入口 | P1 保留；标准出现工具分组概念时改用标准字段并弃用本扩展（见 §8.9） |

## 17. 附录：一次完整调用

```text
1. pi agent:
   POST /mcp  (initialize)
   → 服务端返回 protocolVersion=2025-11-25、capabilities.tools

2. pi agent:
   POST /mcp  (notifications/initialized)
   → 202

3. pi agent:
   POST /mcp  (tools/call)
   { "name": "permission_grant_role_get", "arguments": { "roleId": "r1" } }

4. McpEndpoint:
   解析 JSON-RPC；校验 MCP-Protocol-Version

5. ConsoleAuthenticationFilter:
   Bearer → SessionContext(user, tenant, workspace)

6. McpProtocolService.toolsCall:
   从 body 取 params.name
   catalog.find("permission_grant_role_get")
   authorizer.authorize(binding, context) = allow
   inputValidator.validate(inputSchema, arguments)

7. 进程内调用:
   McpOperationRegistry.find("permission_grant_role_get") → handler.apply(...)

8. 响应:
   R.ok(PermissionGrantReplaceRequest)

9. MCP 结果:
   {
     "content": [{ "type": "text", "text": "{...}" }],
     "structuredContent": { ... },
     "isError": false
   }
```

整个过程中：

- 没有第二个 HTTP 请求；
- 没有拼接 host/port；
- 没有跳过认证或授权；
- pi agent 只知道 `/mcp` 一个地址。
