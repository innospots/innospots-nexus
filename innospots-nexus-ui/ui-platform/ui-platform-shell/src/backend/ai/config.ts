import { join } from "node:path";

/**
 * AI SDK 数据目录。
 *
 * 生产环境建议用 NEXUS_AI_DATA_DIR / NEXUS_AI_CONFIG_DIR 指向持久化卷；
 * 本地开发默认落在 Shell 工作目录的 .nexus-ai。
 */
const dataDir = process.env.NEXUS_AI_DATA_DIR ?? join(process.cwd(), ".nexus-ai");

export const aiDataDir = dataDir;
export const aiConfigDir = process.env.NEXUS_AI_CONFIG_DIR ?? join(dataDir, "config");
