import { corsHeaders, corsJson } from "../cors";

/** BFF JSON 响应。 */
export function aiJson(request: Request, data: unknown, init?: ResponseInit): Response {
  return corsJson(request, data, init);
}

/** BFF 错误响应。 */
export function aiError(
  request: Request,
  status: number,
  code: string,
  message: string,
): Response {
  return corsJson(request, { error: { code, message } }, { status });
}

/** BFF SSE 响应。 */
export function aiSse(request: Request, stream: ReadableStream<Uint8Array>): Response {
  return new Response(stream, {
    headers: {
      ...corsHeaders(request),
      "content-type": "text/event-stream; charset=utf-8",
      "cache-control": "no-cache, no-transform",
      connection: "keep-alive",
    },
  });
}

/** 读取 JSON body；空 body 视为空对象。 */
export async function readJson(request: Request): Promise<Record<string, unknown>> {
  const text = await request.text();
  if (!text.trim()) return {};
  const parsed = JSON.parse(text) as unknown;
  if (parsed === null || typeof parsed !== "object" || Array.isArray(parsed)) {
    throw new Error("invalid_request");
  }
  return parsed as Record<string, unknown>;
}
