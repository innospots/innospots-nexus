"use client";

import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { Suspense, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Login } from "@pactor-app/blocks";
import {
  AppShell,
  NavigationShell,
  ShellLoading,
  ShellUserMenu,
  SkinGallery,
  SkinSwitcher,
  mergeModuleActions,
  mergeModuleComponents,
} from "@pactor-app/shell/client";
import { NavigationLayoutProvider } from "@innospots/ui-platform-app/client";
import { SitemapApp } from "pactor-app";

import { moduleExtensions } from "@generated/pactor/client-registry";

import { createShellFetcher } from "./nav-visibility";
import { nexusHttpHooks } from "./nexus-http-hooks";

/**
 * 工作区外壳：菜单统一来自后端导航接口（经 `/api/menus` 转发），
 * 不再依赖模块装配产物 `menus.json`。
 *
 * <p>模块只提供页面与布局；导航由平台 `console/meta-sitemap.yaml` 决定并按角色
 * catalog 授权裁剪。`session.context` 由本层注入，把菜单交给布局 DSL 的
 * `${data.session.menus}`，`NavigationShell` 据此渲染左轨与二级侧栏。</p>
 */
const builtinComponents = {
  NavigationShell,
  SkinGallery,
  Login,
  UserMenu: ShellUserMenu,
  SkinSwitcher,
};

const shellFetcher = createShellFetcher();

const pageEndpoint = (pageId: string) =>
  `/api/runtime/pages/${encodeURIComponent(pageId)}`;

type MenusPayload = {
  id: string;
  resourceType: "sitemap";
  version: number;
  dslVersion: string;
  layouts: Record<string, unknown>;
  pages: unknown[];
  menus: unknown[];
};

interface WorkspaceShellProps {
  locale: string;
  messages: Record<string, string>;
}

function ShellHost({ locale, messages }: WorkspaceShellProps) {
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const router = useRouter();

  const query = useMemo(
    () => Object.fromEntries(searchParams.entries()),
    [searchParams],
  );

  const [menus, setMenus] = useState<MenusPayload | null>(null);
  const request = useRef<Promise<MenusPayload> | null>(null);

  const loadMenus = useCallback(() => {
    if (request.current) {
      return request.current;
    }
    const pending = fetch("/api/menus", { cache: "no-store", credentials: "include" })
      .then((response) => {
        if (!response.ok) {
          throw new Error(`菜单加载失败：${response.status}`);
        }
        return response.json() as Promise<MenusPayload>;
      })
      .then((data) => {
        setMenus(data);
        return data;
      });
    request.current = pending;
    pending.catch(() => {
      if (request.current === pending) {
        request.current = null;
      }
    });
    return pending;
  }, []);

  useEffect(() => {
    void loadMenus().catch(() => undefined);
  }, [loadMenus]);

  const components = useMemo(
    () => ({
      ...builtinComponents,
      ...mergeModuleComponents(moduleExtensions),
    }),
    [],
  );

  const actions = useMemo(
    () => ({ ...mergeModuleActions(moduleExtensions) }),
    [],
  );

  // 菜单作为 session.context 的一个字段下发：布局 DSL 通过
  // `${data.session.menus}` 读取，避免 SitemapApp 内置 bootstrap 菜单与
  // 后端导航两套来源并存。
  const services = useMemo(
    () => ({
      "session.context": () =>
        Promise.resolve({
          menus: menus?.menus ?? [],
        }),
    }),
    [menus],
  );

  if (menus === null) {
    return <ShellLoading />;
  }

  return (
    <SitemapApp
      sources={["/api/runtime/bootstrap", "/api/menus"]}
      baseUrl=""
      pathname={pathname}
      query={query}
      navigate={(to) => router.push(to)}
      components={components}
      actions={actions}
      services={services}
      httpAdapter={nexusHttpHooks}
      fetcher={shellFetcher}
      pageEndpoint={pageEndpoint}
      locale={locale}
      defaultLocale="zh-CN"
      messages={messages}
      loading={<ShellLoading />}
    />
  );
}

export function WorkspaceShell(props: WorkspaceShellProps) {
  return (
    <NavigationLayoutProvider themeSync={false}>
      <AppShell
        menu={{ mode: "sitemap" }}
        layout={{ variant: "side-fixed" }}
        renderSubApp={() => (
          <Suspense fallback={null}>
            <ShellHost {...props} />
          </Suspense>
        )}
      />
    </NavigationLayoutProvider>
  );
}
