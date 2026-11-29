import { createNexusAi, type NexusAi } from "@innospots/nexus-ai-runtime";

import { aiConfigDir, aiDataDir } from "./config";

/**
 * SDK 单例。
 *
 * Next 的 route handler 可能并发进入，用 Promise 保证只初始化一次；
 * 初始化失败时清空，下一次请求可以重试。
 */
let instance: Promise<NexusAi> | undefined;

export function getNexusAi(): Promise<NexusAi> {
  if (instance === undefined) {
    instance = createNexusAi({
      dataDir: aiDataDir,
      configDir: aiConfigDir,
    }).catch((error) => {
      instance = undefined;
      throw error;
    });
  }
  return instance;
}
