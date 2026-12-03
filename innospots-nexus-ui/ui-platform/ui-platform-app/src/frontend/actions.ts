/**
 * 页面级自定义动作注册表，经 SitemapApp 的 `actions` prop 全局注册。
 * 模板默认为空；需要 DSL 表达式做不到的能力（数组操作 / 定时器 / 剪贴板等）
 * 时在此注册自定义动作，handler 可经 ctx.context.state 直接读写页面
 * StateStore，写入即触发 DSL 树重渲染（与内置 setState 动作同一通道）。
 *
 * ActionHandler 类型见 @pactor-app/runtime。
 */

import type { ActionHandler } from "@pactor-app/runtime";

import { collectDictionaryTypeSavePayload } from "./lib/dictionary-type-save-registry";
import { notifyConsoleSettingsChange } from "./lib/platform-console-settings";

const TENANT_CODE_PATTERN = /^[a-zA-Z0-9_]+$/;

/**
 * AI 接口不可用时的对话提示。
 *
 * <p>用中文字面量而非 i18n key：该 namespace 的词条只随后端 i18n 资源下发，
 * 模块装配产物里没有，用 key 会在气泡里直接显示原始 key。</p>
 */
const AI_UNAVAILABLE_MESSAGE =
    "AI 服务暂不可用。请确认后端已配置 .nexus-ai/secrets.env 与 conf.d 下的模型配置。";

/** 当前时刻 HH:mm，用于会话列表的时间列。 */
function formatClock(): string {
    const now = new Date();
    return `${String(now.getHours()).padStart(2, "0")}:${String(now.getMinutes()).padStart(2, "0")}`;
}

/** 后端返回的消息段（pi SessionManager 结构）。 */
type BackendPart = {
    type?: string;
    text?: string;
    thinking?: string;
    name?: string;
    arguments?: unknown;
    result?: string;
    isError?: boolean;
};

/** 后端会话消息。 */
type BackendMessage = {
    id?: string;
    role?: string;
    content?: BackendPart[] | string;
    timestamp?: number;
};

/**
 * 后端消息 → DSL `MessageListItem`。
 *
 * <p>后端 `content` 是有序段数组（text / thinking / toolCall 等），而
 * `MessageList` 需要 `{ id, role, createdAt, parts: [{ type, content }] }`：
 * 这里把段名与字段名同时做映射，未识别的段降级为纯文本，避免整条消息丢失。</p>
 *
 * <p>助手正文统一映射为 `markdown` 段：`ChatMessagePart` 的 `text` 段会被渲染成
 * `whitespace-pre-wrap` 纯文本（`**加粗**`、反引号、列表都原样显示），只有
 * `markdown` 段才经过 Markdown 渲染器。用户输入仍保持 `text`，避免把用户写的
 * 星号当成标记语法。</p>
 */
function toMessageListItem(message: BackendMessage, index: number): unknown {
    const role = message.role === "user" ? "user" : message.role === "assistant" ? "assistant" : "system";
    const bodyPart = role === "assistant" ? "markdown" : "text";
    const raw = message.content;
    const source: BackendPart[] = typeof raw === "string" ? [{ type: "text", text: raw }] : (raw ?? []);
    const parts: unknown[] = [];
    for (const part of source) {
        switch (part.type) {
            case "text":
                if (part.text) {
                    parts.push({ type: bodyPart, content: part.text });
                }
                break;
            case "thinking":
                if (part.thinking) {
                    // 历史消息视为已经结束的推理，status=done 会渲染「思考完成」并默认折叠；
                    // 运行中的「思考中…」只由流式路径产生，避免跑完还显示 ing 状态。
                    parts.push({ type: "thinking", content: part.thinking, status: "done" });
                }
                break;
            case "toolCall":
            case "tool-call":
                parts.push({
                    type: "tool-call",
                    name: part.name ?? "tool",
                    params: part.arguments,
                    status: part.isError ? "error" : "done",
                    ...(part.result ? { result: part.result } : {}),
                });
                break;
            case "toolResult":
                if (part.result) {
                    parts.push({ type: "tool-result", content: part.result });
                }
                break;
            default:
                if (part.text) {
                    parts.push({ type: bodyPart, content: part.text });
                }
                break;
        }
    }
    if (parts.length === 0) {
        return null;
    }
    return {
        id: message.id ?? `m-${index}`,
        role,
        createdAt: message.timestamp,
        parts,
    };
}

/** 后端会话 → ConversationList 条目。 */
function toConversationItem(session: {
    id?: string;
    agent?: string;
    title?: string;
    updatedAt?: string | number;
    createdAt?: string | number;
}): unknown {
    const title = session.title?.trim() || "新对话";
    const stamp = session.updatedAt ?? session.createdAt;
    const date = typeof stamp === "number" ? new Date(stamp) : stamp ? new Date(stamp) : undefined;
    return {
        id: session.id ?? "",
        title,
        description: session.agent ? `Agent: ${session.agent}` : "",
        time: formatClock(),
        updatedAt: date && !Number.isNaN(date.getTime()) ? date.toISOString() : undefined,
    };
}

export const pactorActions: Record<string, ActionHandler> = {
    "request.errorMessage": (action, ctx) => {
        const message = typeof action.params?.message === "string" ? action.params.message : "";
        return {
            ok: true,
            data: /http request failed: 403\b/.test(message)
                ? ctx.context.i18n.t("common.ui.not-signed-in-or-no-permission")
                : message || ctx.context.i18n.t("common.ui.request-failed"),
        };
    },
    "app.locale": async (action, ctx) => {
        const locale = typeof action.params?.locale === "string"
            ? action.params.locale.trim()
            : "";
        if (locale.length === 0) {
            return {
                ok: false,
                error: new Error(ctx.context.i18n.t("common.ui.change-failed")),
            };
        }
        const response = await fetch("/api/i18n/locale", {
            method: "POST",
            headers: { "content-type": "application/json" },
            body: JSON.stringify({ locale }),
        });
        if (!response.ok) {
            return {
                ok: false,
                error: new Error(ctx.context.i18n.t("common.ui.change-failed")),
            };
        }
        window.location.reload();
        return { ok: true };
    },
    /**
     * 从当前挂载的 DictionaryTypeSavePanel（hideFooter）收集校验后的保存载荷，
     * 供 Drawer / overlay 的 onOk 动作链使用（结果写入 event）。
     */
    "dictionaryType.collectSave": (_action, ctx) => {
        const payload = collectDictionaryTypeSavePayload();
        if (payload == null) {
            return {
                ok: false,
                error: new Error(ctx.context.i18n.t("common.ui.complete-the-dictionary-form-before-saving")),
            };
        }
        return { ok: true, data: payload };
    },
    "dictionaryType.persist": async (_action, ctx) => {
        const payload = collectDictionaryTypeSavePayload();
        if (payload == null) {
            return {
                ok: false,
                error: new Error(ctx.context.i18n.t("common.ui.complete-the-dictionary-form-before-saving")),
            };
        }
        const editingTypeId = ctx.context.state.get("editingTypeId");
        const dictionaryTypeId =
            typeof editingTypeId === "string" ? editingTypeId.trim() : "";
        if (payload.mode === "edit" && dictionaryTypeId.length === 0) {
            return {
                ok: false,
                error: new Error(ctx.context.i18n.t("common.ui.dictionary-type-id-is-missing")),
            };
        }
        const http = ctx.context.http;
        if (payload.mode === "create") {
            await http.request({
                method: "POST",
                url: "/api/d/platform/dictionary-types",
                body: {
                    typeCode: payload.typeCode,
                    typeName: payload.typeName,
                    items: payload.items,
                },
            });
        } else {
            await http.request({
                method: "PUT",
                url: `/api/d/platform/dictionary-types/${encodeURIComponent(dictionaryTypeId)}`,
                body: {
                    typeName: payload.typeName,
                    items: payload.items,
                },
            });
        }
        return { ok: true, data: payload };
    },
    "validate.tenantCode": (action, ctx) => {
        const value = action.params?.["value"];
        const code = typeof value === "string" ? value.trim() : "";
        if (code.length === 0) {
            return {
                ok: false,
                error: new Error(ctx.context.i18n.t("common.ui.enter-a-tenant-code")),
            };
        }
        if (!TENANT_CODE_PATTERN.test(code)) {
            return {
                ok: false,
                error: new Error(ctx.context.i18n.t("common.ui.tenant-codes-support-only-letters-numbers-and-underscores")),
            };
        }
        return { ok: true };
    },
    "console.notifySettingsChange": (action) => {
        const raw = action.params?.siteName;
        const siteName = typeof raw === "string" ? raw.trim() : undefined;
        notifyConsoleSettingsChange(
            siteName && siteName.length > 0 ? { siteName } : undefined,
        );
        return { ok: true };
    },
    /**
     * AI 助手发送：把用户消息写入当前会话 → 调用 Shell BFF 的 AI 接口 → 追加助手消息。
     *
     * <p>DSL 表达式不支持数组字面量，无法用 setState 追加消息，因此由本动作直接
     * 读写 StateStore（写入即触发 DSL 树重渲染）。接口不可用时追加一条错误消息，
     * 保证对话区有可见反馈而不是静默失败。</p>
     *
     * <p>消息结构对齐 `@pactor-app/chat` 的 `MessageListItem`：正文用 `parts`
     * 有序段数组（text / markdown / thinking / tool-call…），`MessageList` 据此渲染。</p>
     */
    "ai.chat.send": async (action, ctx) => {
        const input = typeof action.params?.input === "string" ? action.params.input.trim() : "";
        if (input.length === 0) {
            return { ok: false, error: new Error("empty input") };
        }

        const state = ctx.context.state;
        const existing = state.get("messages");
        const messages: unknown[] = Array.isArray(existing) ? [...existing] : [];
        const nextSeq = messages.length + 1;
        const now = Date.now();

        messages.push({
            id: `u-${nextSeq}`,
            role: "user",
            createdAt: now,
            parts: [{ type: "text", content: input }],
        });
        state.set("messages", messages);
        state.set("streaming", true);
        state.set("lastUserInput", input);

        try {
            // 会话须先在后端创建；本地新会话 id（local-*）不能直接用于发消息
            let sessionId = String(state.get("activeSessionId") ?? "");
            if (sessionId.length === 0 || sessionId.startsWith("local-") || sessionId === "chat-main") {
                const agent = String(state.get("agent") ?? "default") || "default";
                const created = await ctx.context.http.request({
                    method: "POST",
                    url: "/api/ai/sessions",
                    body: { agent, title: input.slice(0, 40) },
                });
                const createdId = (created as { id?: unknown } | null)?.id;
                if (typeof createdId === "string" && createdId.length > 0) {
                    sessionId = createdId;
                    state.set("activeSessionId", sessionId);
                }
            }

            // 流式：占位一条助手消息，随 SSE 增量更新 parts，避免长耗时无反馈
            const assistantId = `a-${nextSeq}`;
            // 流式段落：thinking 先于正文出现，正文开始或本轮结束时收尾为 done
            let thinkingText = "";
            let thinkingClosed = false;
            const buildParts = (content: string): unknown[] => {
                const parts: unknown[] = [];
                if (thinkingText.length > 0) {
                    parts.push({
                        type: "thinking",
                        content: thinkingText,
                        status: thinkingClosed ? "done" : "thinking",
                    });
                }
                if (content.length > 0) {
                    parts.push({ type: "markdown", content });
                }
                return parts;
            };
            const appendAssistant = (): void => {
                const list: unknown[] = [...(state.get("messages") as unknown[])];
                list.push({
                    id: assistantId,
                    role: "assistant",
                    createdAt: Date.now(),
                    parts: buildParts(""),
                    status: "streaming",
                });
                state.set("messages", list);
            };
            const updateAssistant = (content: string, done: boolean): void => {
                if (done) {
                    // 本轮结束：thinking 一并收尾，标题从「思考中…」变为「思考完成」
                    thinkingClosed = true;
                }
                const list = (state.get("messages") as unknown[]).map((item) => {
                    const node = item as { id?: string };
                    return node.id === assistantId
                        ? {
                              ...node,
                              status: done ? "completed" : "streaming",
                              parts: buildParts(content),
                          }
                        : node;
                });
                state.set("messages", list);
            };

            const response = await fetch(
                `/api/ai/sessions/${encodeURIComponent(sessionId)}/messages`,
                {
                    method: "POST",
                    headers: {
                        "content-type": "application/json",
                        accept: "text/event-stream",
                    },
                    body: JSON.stringify({ input }),
                },
            );

            if (!response.ok || response.body === null) {
                const failed: unknown[] = [...(state.get("messages") as unknown[])];
                failed.push({
                    id: `e-${nextSeq}`,
                    role: "system",
                    createdAt: Date.now(),
                    parts: [{ type: "error", message: AI_UNAVAILABLE_MESSAGE }],
                });
                state.set("messages", failed);
                state.set("streaming", false);
                return { ok: false, error: new Error(`http ${response.status}`) };
            }

            appendAssistant();

            // 解析 SSE：event: <name>\ndata: <json>\n\n
            const reader = response.body.getReader();
            const decoder = new TextDecoder();
            let buffer = "";
            let text = "";
            let failed: string | null = null;

            const handleEvent = (rawEvent: string): void => {
                const lines = rawEvent.split("\n");
                let eventName = "message";
                const dataLines: string[] = [];
                for (const line of lines) {
                    if (line.startsWith("event:")) {
                        eventName = line.slice(6).trim();
                    } else if (line.startsWith("data:")) {
                        dataLines.push(line.slice(5).trim());
                    }
                }
                if (dataLines.length === 0) {
                    return;
                }
                let payload: Record<string, unknown> = {};
                try {
                    payload = JSON.parse(dataLines.join("\n")) as Record<string, unknown>;
                } catch {
                    return;
                }
                if (eventName === "thinking_delta") {
                    const delta = typeof payload.delta === "string" ? payload.delta : "";
                    if (delta.length > 0) {
                        thinkingText += delta;
                        updateAssistant(text, false);
                    }
                    return;
                }
                if (eventName === "text_delta") {
                    const delta = typeof payload.delta === "string" ? payload.delta : "";
                    if (delta.length > 0) {
                        text += delta;
                        // 正文开始即表示推理阶段已结束，thinking 收尾为「思考完成」
                        thinkingClosed = true;
                        updateAssistant(text, false);
                    }
                    return;
                }
                if (eventName === "tool_started") {
                    const name = typeof payload.name === "string" ? payload.name : "tool";
                    state.set("activeTool", name);
                    return;
                }
                if (eventName === "tool_finished") {
                    state.set("activeTool", "");
                    return;
                }
                if (eventName === "error") {
                    failed = typeof payload.message === "string" ? payload.message : AI_UNAVAILABLE_MESSAGE;
                }
            };

            for (;;) {
                const { done, value } = await reader.read();
                if (done) {
                    break;
                }
                buffer += decoder.decode(value, { stream: true });
                let boundary = buffer.indexOf("\n\n");
                while (boundary >= 0) {
                    const rawEvent = buffer.slice(0, boundary);
                    buffer = buffer.slice(boundary + 2);
                    if (rawEvent.trim().length > 0) {
                        handleEvent(rawEvent);
                    }
                    boundary = buffer.indexOf("\n\n");
                }
            }

            if (text.trim().length > 0) {
                updateAssistant(text, true);
            } else if (thinkingText.trim().length > 0) {
                // 只有推理没有正文：仍要收尾，否则这个块会一直停在「思考中…」
                updateAssistant("", true);
            } else if (failed !== null) {
                const list = (state.get("messages") as unknown[]).filter(
                    (item) => (item as { id?: string }).id !== assistantId,
                );
                list.push({
                    id: `e-${nextSeq}`,
                    role: "system",
                    createdAt: Date.now(),
                    parts: [{ type: "error", message: failed }],
                });
                state.set("messages", list);
            } else {
                const list = (state.get("messages") as unknown[]).filter(
                    (item) => (item as { id?: string }).id !== assistantId,
                );
                list.push({
                    id: `e-${nextSeq}`,
                    role: "system",
                    createdAt: Date.now(),
                    parts: [{ type: "error", message: AI_UNAVAILABLE_MESSAGE }],
                });
                state.set("messages", list);
            }
            state.set("streaming", false);
            state.set("activeTool", "");
            // 新会话与标题由后端生成，发送后刷新列表才能看到最新条目
            try {
                const list = await ctx.context.http.request({ method: "GET", url: "/api/ai/sessions" });
                const items = (list as { items?: unknown[] } | null)?.items;
                if (Array.isArray(items)) {
                    state.set(
                        "conversations",
                        items.map((item) => toConversationItem(item as Parameters<typeof toConversationItem>[0])),
                    );
                }
            } catch {
                // 列表刷新失败不影响本轮结果
            }
            return { ok: true, data: { sessionId } };
        } catch (error) {
            const failed: unknown[] = [...(state.get("messages") as unknown[])];
            failed.push({
                id: `e-${nextSeq}`,
                role: "system",
                createdAt: Date.now(),
                parts: [{ type: "error", message: AI_UNAVAILABLE_MESSAGE }],
            });
            state.set("messages", failed);
            state.set("streaming", false);
            return {
                ok: false,
                error: error instanceof Error ? error : new Error(String(error)),
            };
        }
    },
    /**
     * 切换 Agent。
     *
     * <p>Agent 决定该会话可用的 tools / mcpServers / skills，且在后端创建会话时固化，
     * 因此切换 Agent 必须换一个新会话：清空当前会话 id 与消息流，下一次发送会
     * 按新 Agent 重新建会话。</p>
     */
    "ai.chat.switchAgent": (action, ctx) => {
        const agent = typeof action.params?.agent === "string" ? action.params.agent.trim() : "";
        if (agent.length === 0) {
            return { ok: false, error: new Error("agent required") };
        }
        const state = ctx.context.state;
        if (state.get("agent") === agent) {
            return { ok: true, data: { agent } };
        }
        state.set("agent", agent);
        state.set("activeSessionId", "");
        state.set("messages", []);
        state.set("streaming", false);
        return { ok: true, data: { agent } };
    },
    /**
     * 新建会话：追加一个会话项并切换为当前会话，清空消息流。
     *
     * <p>会话存储由后端承担；这里只维护本地会话列表用于即时交互，
     * 刷新后以后端返回的会话为准。</p>
     */
    "ai.chat.newSession": (_action, ctx) => {
        const state = ctx.context.state;
        const existing = state.get("conversations");
        const list: unknown[] = Array.isArray(existing) ? [...existing] : [];
        const sessionId = `local-${Date.now().toString(36)}`;
        list.unshift({
            id: sessionId,
            title: `新对话 ${list.length + 1}`,
            description: "",
            time: formatClock(),
            updatedAt: new Date().toISOString(),
        });
        state.set("conversations", list);
        state.set("activeSessionId", sessionId);
        state.set("messages", []);
        state.set("lastUserInput", "");
        return { ok: true, data: { sessionId } };
    },
    /**
     * 加载当前用户的会话列表。
     *
     * <p>会话存储在后端（`<dataDir>/sessions/*.jsonl`），页面只维护展示态；
     * 进入页面与每次发送后都要刷新，否则列表与后端不一致。</p>
     */
    "ai.chat.loadSessions": async (_action, ctx) => {
        const state = ctx.context.state;
        try {
            const raw = await ctx.context.http.request({ method: "GET", url: "/api/ai/sessions" });
            const items = (raw as { items?: unknown[] } | null)?.items;
            const conversations = Array.isArray(items)
                ? items.map((item) => toConversationItem(item as Parameters<typeof toConversationItem>[0]))
                : [];
            state.set("conversations", conversations);
            return { ok: true, data: { count: conversations.length } };
        } catch (error) {
            state.set("conversations", []);
            return {
                ok: false,
                error: error instanceof Error ? error : new Error(String(error)),
            };
        }
    },
    /**
     * 切换会话：加载该会话的历史消息到消息流。
     *
     * <p>消息由后端按会话返回；切换时必须清空并重新载入，否则会把上一个会话的
     * 内容带过来。同时同步该会话的 Agent，保证后续发送用同一 Agent。</p>
     */
    "ai.chat.selectSession": async (action, ctx) => {
        const sessionId = typeof action.params?.sessionId === "string"
            ? action.params.sessionId.trim()
            : "";
        if (sessionId.length === 0) {
            return { ok: false, error: new Error("session id required") };
        }
        const state = ctx.context.state;
        state.set("activeSessionId", sessionId);
        state.set("lastUserInput", "");
        try {
            const raw = await ctx.context.http.request({
                method: "GET",
                url: `/api/ai/sessions/${encodeURIComponent(sessionId)}/messages?limit=200`,
            });
            const items = (raw as { items?: unknown[] } | null)?.items;
            const messages = Array.isArray(items)
                ? items
                      .map((item, index) => toMessageListItem(item as BackendMessage, index))
                      .filter((item) => item !== null)
                : [];
            state.set("messages", messages);
            return { ok: true, data: { count: messages.length } };
        } catch (error) {
            state.set("messages", []);
            return {
                ok: false,
                error: error instanceof Error ? error : new Error(String(error)),
            };
        }
    },
    /** 从会话列表移除指定会话；若删的是当前会话则一并清空消息流。 */
    "ai.chat.removeSession": (action, ctx) => {
        const sessionId = typeof action.params?.sessionId === "string"
            ? action.params.sessionId.trim()
            : "";
        const state = ctx.context.state;
        const existing = state.get("conversations");
        const list: unknown[] = Array.isArray(existing)
            ? (existing as { id?: string }[]).filter((item) => item.id !== sessionId)
            : [];
        state.set("conversations", list);
        if (state.get("activeSessionId") === sessionId) {
            const next = (list[0] as { id?: string } | undefined)?.id ?? "";
            state.set("activeSessionId", next);
            state.set("messages", []);
        }
        return { ok: true, data: { removed: sessionId } };
    },
    /** 重命名会话标题。 */
    "ai.chat.renameSession": (action, ctx) => {
        const sessionId = typeof action.params?.sessionId === "string"
            ? action.params.sessionId.trim()
            : "";
        const title = typeof action.params?.title === "string" ? action.params.title.trim() : "";
        if (sessionId.length === 0 || title.length === 0) {
            return { ok: false, error: new Error("session id and title required") };
        }
        const state = ctx.context.state;
        const existing = state.get("conversations");
        const list = Array.isArray(existing)
            ? (existing as { id?: string; title?: string }[]).map((item) =>
                item.id === sessionId ? { ...item, title } : item,
            )
            : [];
        state.set("conversations", list);
        return { ok: true, data: { sessionId, title } };
    },
};
