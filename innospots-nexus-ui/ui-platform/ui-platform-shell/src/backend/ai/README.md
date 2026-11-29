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
| `NEXUS_AI_DATA_DIR` | `<cwd>/.nexus-ai` | 会话、审计、临时文件 |
| `NEXUS_AI_CONFIG_DIR` | `<dataDir>/config` | YAML 配置目录 |
| `NEXT_PUBLIC_API_BASE_URL` | `http://localhost:8082` | 平台后端地址 |

## 文件

| 文件 | 作用 |
|------|------|
| `config.ts` | 数据/配置目录 |
| `runtime.ts` | `createNexusAi` 单例 |
| `access.ts` | session + `matchedUrls` + page-access |
| `http.ts` | JSON / SSE 响应 |

路由：`src/app/api/ai/[...parts]/route.ts`。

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
