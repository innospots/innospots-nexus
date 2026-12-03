# Shell AI BFF

Shell 后端统一提供 AI 能力，不再经过独立 AI 服务或 Java proxy。

## 依赖

```bash
# 本地联调：先构建 SDK（file: 依赖需要 dist）
pnpm --dir ../../../innospots-nexus-ai/innospots-nexus-ai-runtime build
pnpm install
```

`package.json` 中：

```json
{
  "@innospots/nexus-ai-runtime": "file:../../../innospots-nexus-ai/innospots-nexus-ai-runtime"
}
```

生产环境应改为发布后的 npm 版本。

## 环境变量

| 变量 | 默认 | 说明 |
|------|------|------|
| `NEXUS_AI_DATA_DIR` | `<cwd>/.nexus-ai` | 运行态数据：会话、记忆、审计、临时文件 |
| `NEXUS_AI_CONFIG_DIR` | `<cwd>/config/ai-config.d` | YAML 配置目录（可入版本控制） |
| `NEXT_PUBLIC_API_BASE_URL` | `http://localhost:8082` | 平台后端地址 |

两者必须分离：配置跟随工程维护、可 review；`.nexus-ai/` 是运行态产物，
已在 `.gitignore` 中整体排除。

`.nexus-ai/` 按租户分片，未登录租户域时落在 `default/`：

```text
.nexus-ai/
├── secrets.env              # 全局密钥，跨租户共享
├── default/                 # 默认租户（无 nexus_platform_tenant cookie）
│   ├── sessions/
│   ├── memory/<agent>/<owner>.md
│   ├── memory/<agent>/<owner>.journal.jsonl
│   ├── audit/file-ops-YYYYMMDD.jsonl
│   ├── workspace/
│   └── trash/  tmp/  logs/
└── <tenantId>/              # 租户域登录后，结构同上
```

`NEXUS_AI_TENANT` 不参与：租户来自登录态 cookie `nexus_platform_tenant`，
由 `getNexusAi(tenantId)` 决定使用哪个租户目录；缺省即 `default`。

完整约定见
[ai-runtime-storage.md](../../../../../../innospots-nexus-ai/docs/ai-runtime-storage.md#22-宿主落地约定)。

## 文件

| 文件 | 作用 |
|------|------|
| `config.ts` | 数据/配置目录 |
| `runtime.ts` | `createNexusAi` 单例 |
| `access.ts` | session + `matchedUrls` + page-access |
| `http.ts` | JSON / SSE 响应 |

路由：`src/app/api/ai/[...parts]/route.ts`。

| 方法 | 路径 | 说明 |
|------|------|------|
| `GET` | `/api/ai/agents` | Agent 列表 |
| `POST` | `/api/ai/sessions` | 创建会话 |
| `GET` | `/api/ai/sessions` | 会话列表 |
| `GET` | `/api/ai/sessions/:id` | 会话详情 |
| `DELETE` | `/api/ai/sessions/:id` | 删除会话 |
| `GET` | `/api/ai/sessions/:id/messages` | 会话历史 |
| `POST` | `/api/ai/sessions/:id/messages` | 发送消息（JSON 或 SSE） |
| `GET` | `/api/ai/runs/:id` | run 状态 |
| `POST` | `/api/ai/runs/:id/cancel` | 取消 run |
| `GET` | `/api/ai/memory?agent=:name` | 读取当前用户的记忆 |
| `DELETE` | `/api/ai/memory?agent=:name` | 清空当前用户的记忆 |

记忆接口只读 + 清空，不提供手工写入；`owner` 一律取自已认证用户，
不接受请求参数覆盖。

## 授权

1. Shell 解析 session / access token cookie。
2. `GET /api/public/module-matched-urls` 获取模块 URL 匹配声明。
3. 用 `matchedUrls` 匹配请求路径。
4. 命中后调用 `POST /api/public/page-access/verify`：
   - `GET`/`HEAD` → `grantGroup=view`
   - 写请求 → `grantGroup=operate`
5. 通过后才调用 SDK。

插件声明示例：

```yaml
modules:
  - moduleKey: ai
    displayName:
      en: AI Assistant
    entryPageKey: ai-main
    matchedUrls:
      - /api/ai/**
```

`matchedUrls` 默认空；为空时仅要求登录，不做 URL 级授权。
