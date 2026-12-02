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
        const sessionId = String(state.get("activeSessionId") ?? "chat-main");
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
            const raw = await ctx.context.http.request({
                method: "POST",
                url: `/api/ai/sessions/${encodeURIComponent(sessionId)}/messages`,
                body: { input },
            });
            const payload = (raw ?? {}) as { text?: unknown; runId?: unknown };
            const reply = typeof payload.text === "string" ? payload.text.trim() : "";
            const withReply: unknown[] = [...(state.get("messages") as unknown[])];
            if (reply.length > 0) {
                withReply.push({
                    id: `a-${nextSeq}`,
                    role: "assistant",
                    createdAt: Date.now(),
                    parts: [{ type: "markdown", content: reply }],
                });
            } else {
                withReply.push({
                    id: `e-${nextSeq}`,
                    role: "system",
                    createdAt: Date.now(),
                    parts: [{ type: "error", message: AI_UNAVAILABLE_MESSAGE }],
                });
            }
            state.set("messages", withReply);
            state.set("streaming", false);
            return { ok: true, data: { runId: payload.runId } };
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
    /** 切换会话：写入当前会话 id，并清空本地消息流（消息由后端按会话加载）。 */
    "ai.chat.selectSession": (action, ctx) => {
        const sessionId = typeof action.params?.sessionId === "string"
            ? action.params.sessionId.trim()
            : "";
        if (sessionId.length === 0) {
            return { ok: false, error: new Error("session id required") };
        }
        const state = ctx.context.state;
        state.set("activeSessionId", sessionId);
        state.set("messages", []);
        state.set("lastUserInput", "");
        return { ok: true, data: { sessionId } };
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
