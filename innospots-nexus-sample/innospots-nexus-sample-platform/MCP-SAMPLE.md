# MCP 接入示例（spring-platform sample）

演示如何在 Nexus 运营平台之上叠加一个**领域扩展**，并把它的 REST endpoint 暴露为 MCP tools。

## 涉及模块

| 模块 | 角色 |
|------|------|
| `innospots-nexus-spring-ai-mcp` | MCP Server 的 Spring 装配（`@EnableNexusMcp`） |
| `innospots-nexus-sample-platform` | 示例领域库（公告），声明 `@EndpointModule` / `@EndpointGrant` / `@McpTool` |
| `innospots-nexus-sample-spring-platform` | 可运行宿主，装配领域与 MCP |

## 关键文件

```text
innospots-nexus-sample-platform/
├── SamplePlatformConstant.java              # moduleKey=sample, domainKey=sample
└── console/announcement/
    ├── endpoint/ConsoleAnnouncementEndpoint.java   # 契约：@EndpointGrant + @McpTool
    └── SampleConsoleAnnouncementEndpoint.java      # 实现：@EndpointModule

src/main/resources/
├── META-INF/innos-resources/plugin-declaration.yaml  # MODULE 与权限组声明
└── nexus/console-ai-mcp.yaml                          # MCP 开关与 allowlist

innospots-nexus-sample-spring-platform/
├── EnableNexusSamplePlatform.java            # 组合 @EnableNexusPlatform + @EnableNexusMcp
└── config/
    ├── SampleAnnouncementConfiguration.java  # 领域 Bean 装配（含 @MapperScan）
    └── SampleAnnouncementMcpConfiguration.java # 工具实现注册
```

## 三层声明缺一不可

| 层 | 注解/配置 | 缺失后果 |
|----|-----------|----------|
| 授权与目录 | `@EndpointModule` 在**实现类**上 | endpoint 不进 grant 目录，MCP 永远看不到 |
| 工具标记 | `@McpTool` 在**契约方法**上 | 即使进目录也不会成为 tool |
| 工具实现 | `McpOperationRegistry.register(name, handler)` | `tools/list` 能看到，`tools/call` 返回 `Tool is not wired` |

`@EndpointGrant` 决定授权与审计；`@McpTool` 只决定“是否可作为 tool 暴露”。

## 调用

启动 sample 后：

```bash
# 握手
curl -sS -X POST http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -H 'MCP-Protocol-Version: 2025-11-25' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize",
       "params":{"protocolVersion":"2025-11-25","capabilities":{}}}'

# 取工具 schema
curl -sS -X POST http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}'

# 按模块筛选（本 Server 扩展）
curl -sS -X POST http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{"modules":["sample"]}}'

# 调用工具
curl -sS -X POST http://localhost:8082/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call",
       "params":{"name":"sample_announcement_publish",
                 "arguments":{"title":"Hello","body":"MCP works"}}}'
```

## 配置要点

`nexus/console-ai-mcp.yaml`：

```yaml
nexus:
  ai:
    mcp:
      enabled: true
      tools:
        # 关闭 allowlist = 暴露全部已标注 @McpTool 的工具
        # 生产建议 enabled: true 并显式列 include
        allowlist-enabled: false
```

**默认 `allowlist-enabled: true` 且 `include` 为空时不暴露任何工具。** 这是最容易踩的坑。

## 启动时序

MCP 工具目录依赖 `EndpointGrantManager` 完成资源注册，而 console 的 grant 注册发生在
`ContextRefreshedEvent`，晚于 Spring 预实例化。因此：

- `NexusMcpServerHolder` 在首次访问时构建目录，`ApplicationReadyEvent` 阶段预热；
- `NexusMcpResource` 是惰性委托，避免 Jersey 根资源实例化时目录还是空的。

宿主不要自己在 `@PostConstruct` 里读目录，那时 grant 尚未注册。

## 授权行为

`tools/list` 结果按调用者授权过滤。测试用例通过绑定平台管理员角色跳过资源授权：

```java
PlatformIntegrationTestSupport.ensurePlatformAdministratorRoleAndBindUser(
        jdbcTemplate, PlatformIntegrationTestSupport.DEV_PLATFORM_USER_ID);
```

非管理员调用示例工具需要真实 grant（`sample` 模块的 `view` / `operate` / `create` 分组，
见 `plugin-declaration.yaml`）。

## 测试覆盖

| 测试 | 验证 |
|------|------|
| `SampleMcpCatalogIntegrationTest` | 工具进入目录、按模块分组与筛选、实现已注册 |
| `SampleMcpEndpointIntegrationTest` | `initialize` 协商、`tools/list` schema、`params.modules` 筛选、未知方法错误、405 |

```bash
mvn -pl innospots-nexus-sample/innospots-nexus-sample-spring-platform \
    test -Dtest='SampleMcp*'
```
