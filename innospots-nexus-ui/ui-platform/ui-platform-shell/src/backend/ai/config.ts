import { join } from "node:path";

/**
 * AI SDK 数据目录。
 *
 * 生产环境建议用 NEXUS_AI_DATA_DIR / NEXUS_AI_CONFIG_DIR 指向持久化卷；
 * 本地开发默认落在 Shell 工作目录的 .nexus-ai。
 */
const dataDir = process.env.NEXUS_AI_DATA_DIR ?? join(process.cwd(), ".nexus-ai");

export const aiDataDir = dataDir;

/**
 * AI 配置目录。
 *
 * 优先 `NEXUS_AI_CONFIG_DIR`；否则用仓库内的 `config/ai-config.d`
 * —— 配置跟随工程维护、可 review，与运行态数据目录 `.nexus-ai` 分离。
 * SDK 的 FileConfigSource 会递归扫描该目录下所有 *.yaml，目录名不参与语义。
 */
export const aiConfigDir =
  process.env.NEXUS_AI_CONFIG_DIR ?? join(process.cwd(), "config", "ai-config.d");
