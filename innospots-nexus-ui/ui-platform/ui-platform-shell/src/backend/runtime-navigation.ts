import { cookies } from "next/headers";

import { getPagesIndex, getSitemapMeta, resolveGeneratedDir } from "@pactor-app/shell/server";

import { serverBaseUrl } from "@/backend/config";
import { ACCESS_TOKEN_COOKIE, resolveSessionUser } from "@/backend/session";

/** 后端导航节点（`GET /api/d/platform/navigation/menus`）。 */
type BackendNavigationMenu = {
  menuKey: string;
  menuName: string;
  pageKey?: string | null;
  icon?: string | null;
  children?: BackendNavigationMenu[] | null;
};

/** Shell 菜单节点（SitemapApp `menus`）。 */
export type ShellMenuNode = {
  id: string;
  type: "page" | "group";
  title: string;
  pageId?: string;
  path?: string;
  icon?: string;
  layout?: string;
  hidden?: boolean;
  activeMenu?: string;
  children?: ShellMenuNode[];
};

type PageEntry = ReturnType<typeof getPagesIndex>["pages"][number];

/**
 * 装配产物目录。
 *
 * `getPagesIndex()` 缺省用 `process.cwd()/.generated/pactor`，而 Next 的 SSR 进程
 * cwd 不保证是 shell 工程目录（launchd / 容器启动时不同），因此显式传入。
 */
function generatedOptions(): { generatedDir?: string } {
  const generatedDir = process.env.PACTOR_GENERATED_DIR ?? resolveGeneratedDir();
  return generatedDir ? { generatedDir } : {};
}

/**
 * 后端导航 → Shell 菜单。
 *
 * <p>后端 `pageKey` 是模块内 pageId（如 `role-list`），而 `SitemapApp` 需要装配后的
 * `globalPageId`（如 `console:role-list`）才能解析到页面与公开路径，因此先按 pageId
 * 建索引再回填。</p>
 */
function convertNavigation(
  items: BackendNavigationMenu[],
  byPageId: Map<string, PageEntry>,
): ShellMenuNode[] {
  const nodes: ShellMenuNode[] = [];
  for (const item of items) {
    const children = convertNavigation(item.children ?? [], byPageId);
    if (children.length > 0) {
      nodes.push({
        id: item.menuKey,
        type: "group",
        title: item.menuName,
        ...(item.icon ? { icon: item.icon } : {}),
        children,
      });
      continue;
    }
    const pageKey = item.pageKey?.trim();
    if (!pageKey) {
      continue;
    }
    const page = byPageId.get(pageKey) ?? byModulePageId(byPageId, pageKey);
    if (!page) {
      continue;
    }
    nodes.push({
      id: item.menuKey || page.globalPageId,
      type: "page",
      pageId: page.globalPageId,
      path: page.path,
      title: item.menuName || page.title,
      layout: "admin",
      ...(item.icon ? { icon: item.icon } : {}),
    });
  }
  return nodes;
}

/** 后端有时直接给已带前缀的 pageKey，或仅给模块内 pageId；两种都兜住。 */
function byModulePageId(
  byPageId: Map<string, PageEntry>,
  pageKey: string,
): PageEntry | undefined {
  if (byPageId.has(pageKey)) {
    return byPageId.get(pageKey);
  }
  for (const entry of byPageId.values()) {
    if (entry.pageId === pageKey) {
      return entry;
    }
  }
  return undefined;
}

/**
 * 未出现在导航里的页面补成隐藏路由。
 *
 * <p>`SitemapApp` 的路由解析依赖 `menus` 命中；登录、详情、创建等不在导航中的页面
 * 必须以 `hidden: true` 补入，否则访问会被判为 404。</p>
 */
function appendHiddenRoutes(menus: ShellMenuNode[], pages: PageEntry[]): ShellMenuNode[] {
  const visible = new Set<string>();
  const collect = (nodes: ShellMenuNode[]): void => {
    for (const node of nodes) {
      if (node.pageId) {
        visible.add(node.pageId);
      }
      if (node.children) {
        collect(node.children);
      }
    }
  };
  collect(menus);

  const hidden = pages
    .filter((page) => !visible.has(page.globalPageId))
    .map<ShellMenuNode>((page) => ({
      id: `route:${page.globalPageId}`,
      type: "page",
      pageId: page.globalPageId,
      path: page.path,
      title: page.title,
      layout: "admin",
      hidden: true,
    }));

  return hidden.length > 0 ? [...menus, ...hidden] : menus;
}

/**
 * 构建运行时菜单：唯一来源是后端导航接口，不读取模块装配的 `menus.json`。
 *
 * @param user 当前会话用户；为 null 时仅返回隐藏路由
 * @returns SitemapApp 可合并的 sitemap 文档
 */
export async function buildRuntimeMenus(user: ReturnType<typeof resolveSessionUser>) {
  const options = generatedOptions();
  const { pages } = getPagesIndex(options);
  const meta = getSitemapMeta(options) as {
    dslVersion?: string;
    app?: unknown;
    layouts?: Record<string, unknown>;
  };

  const byPageId = new Map<string, PageEntry>();
  for (const page of pages) {
    if (!byPageId.has(page.globalPageId)) {
      byPageId.set(page.globalPageId, page);
    }
  }

  let menus: ShellMenuNode[] = [];
  if (user) {
    const store = await cookies();
    const token = store.get(ACCESS_TOKEN_COOKIE)?.value?.trim();
    const cookieHeader = store
      .getAll()
      .map((item) => `${item.name}=${item.value}`)
      .join("; ");
    try {
      const response = await fetch(`${serverBaseUrl}/api/d/platform/navigation/menus`, {
        headers: {
          accept: "application/json",
          ...(token ? { authorization: `Bearer ${token}` } : {}),
          ...(cookieHeader ? { cookie: cookieHeader } : {}),
        },
        cache: "no-store",
        signal: AbortSignal.timeout(8000),
      });
      if (response.ok) {
        const payload = (await response.json().catch(() => null)) as
          | { data?: BackendNavigationMenu[] }
          | null;
        if (Array.isArray(payload?.data)) {
          menus = convertNavigation(payload.data, byPageId);
        }
      }
    } catch {
      // 后端不可用时不回退本地菜单：留空菜单，由页面守卫引导重新登录。
      menus = [];
    }
  }

  return {
    id: "shell-menus",
    resourceType: "sitemap" as const,
    version: 1,
    dslVersion: meta.dslVersion ?? "1.0",
    layouts: meta.layouts ?? {},
    pages: [] as unknown[],
    menus: appendHiddenRoutes(menus, pages),
  };
}
