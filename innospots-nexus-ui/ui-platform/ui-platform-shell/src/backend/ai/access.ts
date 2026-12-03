import { cookies } from "next/headers";

import { serverBaseUrl } from "../config";
import {
  ACCESS_TOKEN_COOKIE,
  PLATFORM_TENANT_COOKIE,
  resolveSessionUser,
  type ShellSessionUser,
} from "../session";

/**
 * Shell BFF 的统一授权：
 *
 * 1. 登录态来自 Shell session / 平台 access token cookie；
 * 2. 从平台读取模块 matchedUrls，判断请求 URL 属于哪个 MODULE；
 * 3. 命中后调用页面授权校验，确认当前用户拥有该模块的 view/operate 分组。
 *
 * 未命中任何 matchedUrls 时只要求登录，业务接口自身的授权仍由下游负责。
 */

export interface ModuleMatchedUrl {
  domainKey: string;
  moduleKey: string;
  entryPageKey?: string;
  matchedUrls: string[];
}

export interface AiAccessResult {
  allowed: boolean;
  user?: ShellSessionUser;
  /** 当前租户 id；平台身份登录时为 undefined。 */
  tenantId?: string;
  reason?: string;
  /** 平台 401：前端应跳转登录 */
  authFailure?: boolean;
}

interface MatchedUrlEnvelope {
  success?: boolean;
  data?: ModuleMatchedUrl[];
}

interface PageAccessEnvelope {
  success?: boolean;
  message?: string;
  data?: { allowed?: boolean; reason?: string };
}

const MATCHED_URLS_TTL_MS = 30_000;
let matchedUrlsCache: { at: number; value: ModuleMatchedUrl[] } | undefined;

export async function verifyAiAccess(
  request: Request,
  path: string,
): Promise<AiAccessResult> {
  const store = await cookies();
  const user = resolveSessionUser(store);
  if (user === null) {
    return { allowed: false, reason: "Authentication is required", authFailure: true };
  }
  const tenant = store.get(PLATFORM_TENANT_COOKIE)?.value?.trim();
  const tenantId = tenant && tenant.length > 0 ? tenant : undefined;

  const accessToken = store.get(ACCESS_TOKEN_COOKIE)?.value?.trim();
  const cookieHeader = request.headers.get("cookie") ?? "";
  const modules = await loadModuleMatchedUrls();
  const matched = modules.find((module) =>
    module.matchedUrls.some((pattern) => matchUrl(pattern, path)),
  );
  if (matched === undefined) {
    return { allowed: true, user, ...(tenantId ? { tenantId } : {}) };
  }

  const grantGroup = isReadMethod(request.method) ? "view" : "operate";
  const pageKey = matched.entryPageKey?.trim() || matched.moduleKey;
  try {
    const response = await fetch(`${serverBaseUrl}/api/public/page-access/verify`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        ...(cookieHeader ? { cookie: cookieHeader } : {}),
        ...(accessToken ? { authorization: `Bearer ${accessToken}` } : {}),
      },
      body: JSON.stringify({
        domainKey: matched.domainKey,
        moduleKey: matched.moduleKey,
        pageKey,
        grantGroup,
        accessMode: "grant",
        requests: [{ method: request.method, url: path }],
      }),
      cache: "no-store",
      signal: AbortSignal.timeout(5000),
    });
    const payload = (await response.json().catch(() => null)) as PageAccessEnvelope | null;
    if (response.status === 401) {
      return {
        allowed: false,
        user,
        ...(tenantId ? { tenantId } : {}),
        reason: payload?.data?.reason ?? "Authentication expired",
        authFailure: true,
      };
    }
    const allowed = response.ok && payload?.success !== false && payload?.data?.allowed === true;
    return {
      allowed,
      user,
      ...(tenantId ? { tenantId } : {}),
      reason: payload?.data?.reason ?? payload?.message ?? (allowed ? "OK" : "Forbidden"),
    };
  } catch (error) {
    return {
      allowed: false,
      user,
      ...(tenantId ? { tenantId } : {}),
      reason: `Access verification unavailable: ${
        error instanceof Error ? error.message : String(error)
      }`,
    };
  }
}

async function loadModuleMatchedUrls(): Promise<ModuleMatchedUrl[]> {
  const now = Date.now();
  if (matchedUrlsCache !== undefined && now - matchedUrlsCache.at < MATCHED_URLS_TTL_MS) {
    return matchedUrlsCache.value;
  }
  try {
    const response = await fetch(`${serverBaseUrl}/api/public/module-matched-urls`, {
      cache: "no-store",
      signal: AbortSignal.timeout(3000),
    });
    const payload = (await response.json().catch(() => null)) as MatchedUrlEnvelope | null;
    const value = Array.isArray(payload?.data) ? payload.data : [];
    matchedUrlsCache = { at: now, value };
    return value;
  } catch {
    return matchedUrlsCache?.value ?? [];
  }
}

/** 简单 Ant 风格匹配：`**` 任意后缀，`*` 单段。 */
export function matchUrl(pattern: string, path: string): boolean {
  const expression = pattern
    .split("**")
    .map((part) => part.split("*").map(escapeRegExp).join("[^/]*"))
    .join(".*");
  return new RegExp(`^${expression}$`).test(path);
}

function escapeRegExp(value: string): string {
  return value.replace(/[.+?^${}()|[\]\\]/g, "\\$&");
}

function isReadMethod(method: string): boolean {
  return method === "GET" || method === "HEAD";
}
