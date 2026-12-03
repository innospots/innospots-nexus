import { verifyAiAccess } from "@/backend/ai/access";
import { aiError, aiJson, aiSse, readJson } from "@/backend/ai/http";
import { getNexusAi } from "@/backend/ai/runtime";
import { corsHeaders, corsPreflight } from "@/backend/cors";
/**
 * Shell BFF：AI 能力的唯一对外入口。
 *
 * 认证/授权由 Shell 统一完成（session + matchedUrls + page-access），
 * 通过后直接调用 @innospots/nexus-ai-runtime SDK；不再经过独立 AI 服务或 proxy。
 */
export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type Context = { params: Promise<{ parts?: string[] }> };

async function handle(request: Request, context: Context): Promise<Response> {
  const { parts = [] } = await context.params;
  const path = new URL(request.url).pathname;
  const access = await verifyAiAccess(request, path);
  if (access.user === undefined) {
    return aiError(request, 401, "authentication_required", access.reason ?? "Authentication is required");
  }
  if (!access.allowed) {
    return aiError(request, 403, "forbidden", access.reason ?? "Forbidden");
  }

  const owner = access.user.id;
  const method = request.method.toUpperCase();
  const [resource, id, action] = parts;

  try {
    // 按租户取实例：无租户 cookie 时落到默认租户目录，绝不与其他租户共享 SessionStore。
    const ai = await getNexusAi(access.tenantId);

    if (resource === "agents" && method === "GET") {
      return aiJson(request, { items: ai.listAgents() });
    }

    if (resource === "sessions" && id === undefined) {
      if (method === "GET") {
        return aiJson(request, { items: await ai.listSessions(owner) });
      }
      if (method === "POST") {
        const body = await readJson(request);
        const agent = typeof body.agent === "string" ? body.agent : "";
        if (!agent) return aiError(request, 400, "invalid_request", "agent is required");
        const session = ai.createSession({
          agent,
          owner,
          title: typeof body.title === "string" ? body.title : undefined,
        });
        return aiJson(request, session, { status: 201 });
      }
    }

    if (resource === "sessions" && id !== undefined && action === undefined) {
      if (method === "GET") {
        const session = await ai.getSession(id, owner);
        if (!session) return aiError(request, 404, "session_not_found", "Session not found");
        return aiJson(request, session);
      }
      if (method === "DELETE") {
        const deleted = await ai.deleteSession(id, owner);
        if (!deleted) return aiError(request, 404, "session_not_found", "Session not found");
        return new Response(null, { status: 204, headers: corsHeaders(request) });
      }
    }

    if (resource === "sessions" && id !== undefined && action === "messages") {
      if (method === "GET") {
        const url = new URL(request.url);
        const limit = Number(url.searchParams.get("limit") ?? 50);
        return aiJson(request, {
          items: await ai.listMessages(id, owner, Number.isFinite(limit) ? limit : 50),
        });
      }
      if (method === "POST") {
        const body = await readJson(request);
        const input = typeof body.input === "string" ? body.input : "";
        if (!input.trim()) return aiError(request, 400, "invalid_request", "input is required");

        const wantsStream = (request.headers.get("accept") ?? "").includes("text/event-stream");
        if (wantsStream) {
          return aiSse(request, runEventStream(ai, id, owner, input));
        }

        let text = "";
        const result = await ai.run({
          sessionId: id,
          owner,
          input,
          onEvent: (event) => {
            if (event.event === "text_delta") {
              text += (event.data as { delta?: string }).delta ?? "";
            }
          },
        });
        return aiJson(
          request,
          { ...result, text },
          { status: result.status === "failed" ? 502 : 200 },
        );
      }
    }

    if (resource === "runs" && id !== undefined && action === undefined && method === "GET") {
      const run = ai.getRun(id);
      if (!run) return aiError(request, 404, "run_not_found", "Run not found");
      return aiJson(request, run);
    }

    if (resource === "runs" && id !== undefined && action === "cancel" && method === "POST") {
      if (!ai.cancelRun(id)) {
        return aiError(request, 409, "run_not_active", "Run is not active");
      }
      return aiJson(request, { runId: id, status: "aborted" });
    }

    if (resource === "memory" && id === undefined) {
      const agent = new URL(request.url).searchParams.get("agent") ?? "";
      if (!agent) return aiError(request, 400, "invalid_request", "agent is required");
      if (method === "GET") {
        return aiJson(request, ai.getMemory(agent, owner));
      }
      if (method === "DELETE") {
        const cleared = ai.clearMemory(agent, owner);
        return aiJson(request, { agent, cleared });
      }
    }

    return aiError(request, 404, "path_not_found", "Path not found");
  } catch (error) {
    return mapError(request, error);
  }
}

function runEventStream(
  ai: Awaited<ReturnType<typeof getNexusAi>>,
  sessionId: string,
  owner: string,
  input: string,
): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  return new ReadableStream<Uint8Array>({
    async start(controller) {
      const send = (event: string, data: unknown) => {
        controller.enqueue(encoder.encode(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`));
      };
      const heartbeat = setInterval(() => send("heartbeat", { ts: Date.now() }), 15_000);
      try {
        const result = await ai.run({
          sessionId,
          owner,
          input,
          onEvent: (event) => send(event.event, event.data),
        });
        send("run_completed", result);
      } catch (error) {
        send("error", { message: error instanceof Error ? error.message : String(error) });
      } finally {
        clearInterval(heartbeat);
        controller.close();
      }
    },
  });
}

function mapError(request: Request, error: unknown): Response {
  const message = error instanceof Error ? error.message : String(error);
  if (error instanceof SyntaxError || message === "invalid_request") {
    return aiError(request, 400, "invalid_request", "Invalid JSON request");
  }
  if (message === "session_not_found" || message === "agent_not_found") {
    return aiError(request, 404, message, message);
  }
  if (message === "owner_required" || message === "agent_required") {
    return aiError(request, 400, message, message);
  }
  if (message === "limit_exceeded") {
    return aiError(request, 429, message, "Too many concurrent runs");
  }
  return aiError(request, 500, "internal_error", "AI request failed");
}

export const GET = handle;
export const POST = handle;
export const DELETE = handle;
export const OPTIONS = corsPreflight;
