import { cookies } from "next/headers";

import { serverBaseUrl } from "@/backend/config";
import { corsHeaders, corsPreflight } from "@/backend/cors";

/**
 * 页面授权校验代理。
 *
 * <p>前端运行时在渲染 `access-mode: grant` 的页面 DSL 前会请求本路径，携带
 * domain/module/pageKey/grantGroup 与页面内声明的 action 请求，由平台端
 * {@code /api/public/page-access/verify} 结合调用者 grant 给出裁决。</p>
 *
 * <p>Shell 作为 BFF 必须提供该入口：否则请求会落到工作区 catch-all 被判 404，
 * 页面授权恒失败，表现为所有 grant 页面都显示“页面不存在”。这里只做透传，
 * 鉴权权威判定仍在平台端。</p>
 */
export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function POST(request: Request): Promise<Response> {
  const store = await cookies();
  const cookieHeader = request.headers.get("cookie") ?? "";
  const authorization = request.headers.get("authorization") ?? "";

  let body: string;
  try {
    body = await request.text();
  } catch {
    return Response.json(
      { success: false, message: "Invalid request body" },
      { status: 400, headers: corsHeaders(request) },
    );
  }

  let upstream: Response;
  try {
    upstream = await fetch(`${serverBaseUrl}/api/public/page-access/verify`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        ...(cookieHeader ? { cookie: cookieHeader } : {}),
        ...(authorization ? { authorization } : {}),
      },
      body: body.length > 0 ? body : "{}",
      cache: "no-store",
      signal: AbortSignal.timeout(8000),
    });
  } catch (error) {
    return Response.json(
      {
        success: false,
        message: `Access verification unavailable: ${
          error instanceof Error ? error.message : String(error)
        }`,
        data: { allowed: false },
      },
      { status: 503, headers: corsHeaders(request) },
    );
  }

  const payload = await upstream.text();
  return new Response(payload, {
    status: upstream.status,
    headers: {
      ...corsHeaders(request),
      "content-type": upstream.headers.get("content-type") ?? "application/json",
    },
  });
}

export const OPTIONS = corsPreflight;
