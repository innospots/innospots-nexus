import { createNexusAi, DEFAULT_TENANT_ID, type NexusAi } from "@innospots/nexus-ai-runtime";

import { aiConfigDir, aiDataDir } from "./config";

/**
 * SDK 实例缓存，按租户隔离。
 *
 * 每个租户拥有独立的 `sessions`、`memory` 等运行态目录
 * （`<dataDir>/<tenantId>/...`），因此必须各自持有实例：
 * `SessionStore` 在构造时绑定 `sessionDir`，共享实例会导致跨租户读写。
 *
 * Next 的 route handler 可能并发进入，用 Promise 保证同一租户只初始化一次；
 * 初始化失败时清除该条目，下一次请求可以重试。
 */
const instances = new Map<string, Promise<NexusAi>>();

/**
 * 获取指定租户的 SDK 实例。
 *
 * @param tenantId 租户 id；undefined 时使用默认租户
 * @returns 该租户的 SDK 实例
 */
export function getNexusAi(tenantId?: string): Promise<NexusAi> {
  const resolved = tenantId?.trim() || DEFAULT_TENANT_ID;
  const cached = instances.get(resolved);
  if (cached !== undefined) {
    return cached;
  }
  const created = createNexusAi({
    dataDir: aiDataDir,
    configDir: aiConfigDir,
    tenantId: resolved,
  }).catch((error) => {
    instances.delete(resolved);
    throw error;
  });
  instances.set(resolved, created);
  return created;
}
