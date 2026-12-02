import { cookies } from "next/headers";

import { resolveSessionUser } from "@/backend/session";
import { buildRuntimeMenus } from "@/backend/runtime-navigation";

/**
 * 运行时菜单：唯一来源是后端导航接口
 * `GET /api/d/platform/navigation/menus`（读取平台的 `console/meta-sitemap.yaml`
 * 并按当前角色的 catalog 授权裁剪）。
 *
 * <p>Shell 不再从模块装配产物 `menus.json` 取菜单；模块只提供页面与布局，
 * 菜单统一在本接口产出，供 `SitemapApp` 与 `session.context` 使用。</p>
 */
export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(): Promise<Response> {
  const store = await cookies();
  const user = resolveSessionUser(store);
  const body = await buildRuntimeMenus(user);
  return Response.json(body, { headers: { "cache-control": "no-store" } });
}
