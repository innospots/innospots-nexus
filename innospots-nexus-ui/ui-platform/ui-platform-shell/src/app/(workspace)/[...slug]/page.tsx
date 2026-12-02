import { notFound } from "next/navigation";
import { existsSync } from "node:fs";
import path from "node:path";

import { resolvePublicPath } from "@pactor-app/shell/server";

type PageProps = {
  params: Promise<{ slug: string[] }>;
};

/**
 * 解析装配产物目录。
 *
 * `resolvePublicPath` 缺省读 `process.cwd()/.generated/pactor`，但 Next 的 SSR
 * 进程 cwd 不保证是 shell 工程目录（launchd、容器、从上级目录启动 dev 时都可能不同），
 * 结果是已装配的路由被判成 404。这里依次尝试：
 *   1. `PACTOR_GENERATED_DIR`（部署时可显式指定）
 *   2. `process.cwd()/.generated/pactor`
 *   3. 从上级目录回推工程根的 `.generated/pactor`
 */
function resolveGeneratedDir(): string | undefined {
  const candidates = [
    process.env.PACTOR_GENERATED_DIR,
    path.join(process.cwd(), ".generated", "pactor"),
    path.resolve(process.cwd(), "..", ".generated", "pactor"),
  ].filter((value): value is string => typeof value === "string" && value.length > 0);

  for (const candidate of candidates) {
    if (existsSync(path.join(candidate, "assembly.json"))) {
      return candidate;
    }
  }
  return undefined;
}

/**
 * 必选 catch-all：不匹配根路径 `/`（由 next.config.ts 重定向到 /console），
 * 其余路径交给装配路由索引校验后由 layout 中的 PactorShellHost 渲染。
 */
export default async function WorkspaceCatchAllPage({ params }: PageProps) {
  const { slug } = await params;
  const publicPath = "/" + slug.join("/");
  const generatedDir = resolveGeneratedDir();
  const resolved = generatedDir
    ? resolvePublicPath(publicPath, { generatedDir })
    : resolvePublicPath(publicPath);

  if (!resolved) {
    notFound();
  }
  return null;
}
