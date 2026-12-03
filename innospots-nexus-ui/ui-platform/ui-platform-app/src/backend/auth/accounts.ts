/**
 * 控制台会话用户形状（sitemap / 懒加载页鉴权用）。
 * 登录经 {@code /api/auth/platform-login} 写入平台 access token cookie，不再使用本地 mock 账号。
 */
export interface DemoUser {
  id: string;
  username: string;
  name: string;
  roles: string[];
  permissions: string[];
}

/** 平台登录后由 BFF 写入，转发层带给后端 {@code Authorization: Bearer}。 */
/** 平台登录后由 BFF 写入，转发层带给后端 {@code Authorization: Bearer}。 */
export const ACCESS_TOKEN_COOKIE = "nexus_platform_access_token";

/** 与 access token 同生命周期，供 sitemap 展示登录名。 */
export const PLATFORM_LOGIN_COOKIE = "nexus_platform_login";

/**
 * 当前租户 id。
 *
 * <p>仅在租户域登录/选择租户后存在；平台身份登录（IDENTITY 令牌）没有租户，
 * 此时不写该 cookie，AI SDK 退化为单租户目录布局。</p>
 */
export const PLATFORM_TENANT_COOKIE = "nexus_platform_tenant";

/** 历史演示会话 cookie 名；登出时清理残留。 */
export const LEGACY_DEMO_SESSION_COOKIE = "pactor_demo_session";

type CookieReader = {
  get: (name: string) => { value: string } | undefined;
};

function platformUserFromCookies(store: CookieReader): DemoUser | null {
  const accessToken = store.get(ACCESS_TOKEN_COOKIE)?.value?.trim();
  if (!accessToken) {
    return null;
  }
  const login = store.get(PLATFORM_LOGIN_COOKIE)?.value?.trim() || "platform";
  return {
    id: `platform-${login}`,
    username: login,
    name: login,
    roles: [],
    permissions: [],
  };
}

/** 解析当前请求会话（平台 access token cookie）。 */
export function resolveSessionUser(store: CookieReader): DemoUser | null {
  return platformUserFromCookies(store);
}

export function readPlatformAccessToken(store: CookieReader): string | undefined {
  const value = store.get(ACCESS_TOKEN_COOKIE)?.value?.trim();
  return value && value.length > 0 ? value : undefined;
}
