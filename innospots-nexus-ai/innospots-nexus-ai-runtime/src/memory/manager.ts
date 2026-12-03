import type { SessionManager } from "@earendil-works/pi-coding-agent";
import type { AgentProfile, ConfigSnapshot, MemorySettings } from "../config/loader.js";
import type { ModelRegistry } from "../model/registry.js";
import type { MessageView, SessionStore } from "../session/store.js";
import { consolidateMemory, memoryBlock, shouldConsolidateOnContext, shouldConsolidateOnTurns } from "./consolidator.js";
import type { MemoryCursor, MemoryTrigger, MemoryView, MemoryStore } from "./store.js";

/** 会话级记忆状态，写入 `custom` entry，不参与 LLM 上下文。 */
interface SessionMemoryState {
  /** 上次整理时的 user 消息总数基线。 */
  turnBaseline: number;
  /** 上次整理时是否处于上下文超阈值区间。 */
  aboveThreshold: boolean;
  /** 上次整理完成时间。 */
  lastConsolidatedAt?: string;
}

const SESSION_STATE_TYPE = "nexus.memory.state";
const DIGEST_MAX_BYTES = 64 * 1024;

/** 运行时触发所需的事实。 */
export interface RunMemoryFacts {
  manager: SessionManager;
  contextTokens: number;
  contextWindow: number;
}

/**
 * 记忆编排器。
 *
 * <p>负责触发判定、增量整理、注入文本生成与并发抑制。记忆按
 * `(agent, owner)` 隔离，不同 Agent 互不影响。</p>
 */
export class MemoryManager {
  private readonly store: MemoryStore;
  private readonly sessions: SessionStore;
  private readonly snapshot: ConfigSnapshot;
  private readonly models: ModelRegistry;
  private readonly inflight = new Map<string, Promise<void>>();
  private readonly pending = new Set<Promise<void>>();
  private readonly sessionStart = new Map<string, Promise<void>>();

  constructor(input: {
    store: MemoryStore;
    sessions: SessionStore;
    snapshot: ConfigSnapshot;
    models: ModelRegistry;
  }) {
    this.store = input.store;
    this.sessions = input.sessions;
    this.snapshot = input.snapshot;
    this.models = input.models;
  }

  /** 读取某 Agent 对某用户的记忆。 */
  view(agent: string, owner: string): MemoryView {
    return this.store.view(agent, owner);
  }

  /** 清空记忆。 */
  clear(agent: string, owner: string): boolean {
    return this.store.clear(agent, owner);
  }

  /** 生成注入上下文的记忆片段；未启用或无内容时返回空字符串。 */
  inject(profile: AgentProfile, owner: string): string {
    if (!profile.memory.enabled) {
      return "";
    }
    return memoryBlock(this.store.read(profile.name, owner), profile.memory.maxInjectBytes);
  }

  /**
   * 新建会话时的历史整理。
   *
   * <p>只处理 `updatedAt` 晚于水位的历史会话，按更新时间倒序取上限条数。</p>
   */
  onSessionStart(agent: string, owner: string): Promise<void> {
    const profile = this.snapshot.agents.get(agent);
    if (!profile || !profile.enabled || !profile.memory.enabled || !profile.memory.consolidateOnSessionStart) {
      return Promise.resolve();
    }
    const promise = this.enqueue(agent, owner, "session_start", (settings) =>
      this.consolidateHistory(agent, owner, profile, settings),
    );
    this.sessionStart.set(memoryKey(agent, owner), promise);
    return promise;
  }

  /**
   * 有界等待「新建会话时的历史整理」。
   *
   * <p>只等待本次会话创建触发的整理，且不超过 `sessionStartWaitMs`；
   * 超时或失败都直接放行，绝不让首个 run 因此失败或长时间阻塞。</p>
   *
   * @param agent AgentProfile 名称
   * @param owner 已认证用户标识
   * @returns 等待结束（不代表整理一定成功）
   */
  async awaitSessionStart(agent: string, owner: string): Promise<void> {
    const settings = this.snapshot.agents.get(agent)?.memory;
    if (!settings || settings.sessionStartWaitMs <= 0) {
      return;
    }
    const promise = this.sessionStart.get(memoryKey(agent, owner));
    if (!promise) {
      return;
    }
    let timer: ReturnType<typeof setTimeout> | undefined;
    const timeout = new Promise<void>((resolve) => {
      timer = setTimeout(resolve, settings.sessionStartWaitMs);
    });
    try {
      await Promise.race([promise.catch(() => undefined), timeout]);
    } finally {
      if (timer) {
        clearTimeout(timer);
      }
      // 已等待过即释放引用；同一用户的后续 run 会立即放行。
      if (this.sessionStart.get(memoryKey(agent, owner)) === promise) {
        this.sessionStart.delete(memoryKey(agent, owner));
      }
    }
  }

  /**
   * run 结束后的运行期整理。
   *
   * <p>上下文比例与轮次双闸门；只有越过闸门才产生一次整理，
   * 因此持续高于 50% 不会每轮都写记忆。</p>
   */
  onRunFinished(profile: AgentProfile, owner: string, facts: RunMemoryFacts): Promise<void> {
    if (!profile.memory.enabled) {
      return Promise.resolve();
    }
    const settings = profile.memory;
    const state = this.readSessionState(facts.manager);
    const turnCount = Math.max(0, this.userCount(facts.manager) - state.turnBaseline);
    const ratio = facts.contextWindow > 0 ? facts.contextTokens / facts.contextWindow : 0;
    // 上下文回落到 reentry 之下说明超阈值区间已经结束；清除锁存，
    // 下次再跨越阈值才算一次新的「首次跨越」。
    if (state.aboveThreshold && ratio <= settings.contextReentryRatio) {
      this.writeSessionState(facts.manager, { ...state, aboveThreshold: false });
    }
    const cursor: MemoryCursor = {
      lastTurnCount: state.turnBaseline,
      aboveThreshold: state.aboveThreshold && ratio > settings.contextReentryRatio,
      ...(state.lastConsolidatedAt ? { lastConsolidatedAt: state.lastConsolidatedAt } : {}),
    };
    const byContext = shouldConsolidateOnContext(
      settings,
      cursor,
      turnCount,
      facts.contextTokens,
      facts.contextWindow,
    );
    const byTurns = !byContext && shouldConsolidateOnTurns(settings, turnCount);
    if (!byContext && !byTurns) {
      return Promise.resolve();
    }
    return this.enqueue(profile.name, owner, byContext ? "context_threshold" : "turn_interval", (resolved) =>
      this.consolidateSession(profile, owner, resolved, facts, byContext),
    );
  }

  /** 等待所有后台整理结束。 */
  async idle(): Promise<void> {
    while (this.pending.size > 0) {
      await Promise.allSettled([...this.pending]);
    }
  }

  private enqueue(
    agent: string,
    owner: string,
    trigger: MemoryTrigger,
    task: (settings: MemorySettings) => Promise<void>,
  ): Promise<void> {
    const key = memoryKey(agent, owner);
    if (this.inflight.has(key)) {
      // 同一 (agent, owner) 同时只允许一次整理，后到者跳过本轮。
      return Promise.resolve();
    }
    const profile = this.snapshot.agents.get(agent);
    const settings = profile?.memory;
    if (!settings) {
      return Promise.resolve();
    }
    const run = (async () => {
      try {
        await task(settings);
      } catch (error) {
        this.store.append({
          ts: new Date().toISOString(),
          trigger,
          agent,
          owner,
          result: "failed",
          sessions: [],
          messages: 0,
          bytesBefore: Buffer.byteLength(this.store.read(agent, owner)),
          bytesAfter: Buffer.byteLength(this.store.read(agent, owner)),
          errorCode: error instanceof Error ? error.message.slice(0, 200) : "memory_failed",
        });
      }
    })().finally(() => {
      this.inflight.delete(key);
      this.pending.delete(run);
    });
    this.inflight.set(key, run);
    this.pending.add(run);
    return run;
  }

  private async consolidateHistory(
    agent: string,
    owner: string,
    profile: AgentProfile,
    settings: MemorySettings,
  ): Promise<void> {
    const cursor = this.store.cursor(agent, owner);
    const all = await this.sessions.list(owner);
    const pendingSessions = all
      .filter((item) => item.agent === agent)
      .filter((item) => !cursor.summarizedUntil || item.updatedAt > cursor.summarizedUntil)
      .sort((a, b) => b.updatedAt.localeCompare(a.updatedAt))
      .slice(0, settings.maxSessionsPerConsolidation)
      .sort((a, b) => a.updatedAt.localeCompare(b.updatedAt));
    if (pendingSessions.length === 0) {
      return;
    }
    const parts: string[] = [];
    const ids: string[] = [];
    let messages = 0;
    for (const summary of pendingSessions) {
      const opened = await this.sessions.find(summary.id, owner);
      if (!opened) {
        continue;
      }
      const history = this.sessionHistory(opened.manager, settings.maxMessagesPerConsolidation);
      const digest = digestOf(history);
      if (!digest) {
        continue;
      }
      ids.push(summary.id);
      messages += history.length;
      parts.push(`### Session ${summary.id} (${summary.updatedAt})\n${digest}`);
    }
    if (parts.length === 0) {
      return;
    }
    const watermark = pendingSessions[pendingSessions.length - 1].updatedAt;
    await this.write(agent, owner, profile, settings, "session_start", parts.join("\n\n"), {
      sessions: ids,
      messages,
      sessionsSummarizedUntil: watermark,
    });
  }

  private async consolidateSession(
    profile: AgentProfile,
    owner: string,
    settings: MemorySettings,
    facts: RunMemoryFacts,
    byContext: boolean,
  ): Promise<void> {
    const history = this.sessionHistory(facts.manager, settings.maxMessagesPerConsolidation);
    const digest = digestOf(history);
    if (!digest) {
      return;
    }
    const ratio = facts.contextWindow > 0 ? facts.contextTokens / facts.contextWindow : 0;
    await this.write(
      profile.name,
      owner,
      profile,
      settings,
      byContext ? "context_threshold" : "turn_interval",
      digest,
      {
        sessions: [facts.manager.getSessionId()],
        messages: history.length,
      },
    );
    // 基线取当前 user 消息总数：压缩会缩短上下文，用绝对计数才不会重复计数。
    this.writeSessionState(facts.manager, {
      turnBaseline: this.userCount(facts.manager),
      aboveThreshold: byContext && ratio >= settings.contextThresholdRatio,
      lastConsolidatedAt: new Date().toISOString(),
    });
  }

  private async write(
    agent: string,
    owner: string,
    profile: AgentProfile,
    settings: MemorySettings,
    trigger: MemoryTrigger,
    conversation: string,
    extra: { sessions: string[]; messages: number; sessionsSummarizedUntil?: string },
  ): Promise<void> {
    const previous = this.store.read(agent, owner);
    const modelName = settings.model ?? profile.model;
    const resolved = this.models.resolve(modelName);
    const output = await consolidateMemory({
      agent,
      owner,
      settings,
      model: resolved.model,
      streamFn: (model, ctx, options) => this.models.getModels().streamSimple(model, ctx, {
        ...(options ?? {}),
        apiKey: resolved.apiKey,
      } as any),
      apiKey: resolved.apiKey,
      previous,
      conversation: truncateBytes(conversation, DIGEST_MAX_BYTES),
      trigger,
    });
    if (output.result === "ok") {
      this.store.write(agent, owner, output.content, settings.maxMemoryBytes);
    }
    this.store.append({
      ts: new Date().toISOString(),
      trigger,
      agent,
      owner,
      result: output.result,
      sessions: extra.sessions,
      messages: extra.messages,
      bytesBefore: Buffer.byteLength(previous),
      bytesAfter: Buffer.byteLength(output.result === "ok" ? output.content : previous),
      // 只有「会话起点整理」推进会话水位；运行期整理不得改动它，
      // 否则未整理的历史会话会被永久跳过。
      ...(extra.sessionsSummarizedUntil ? { sessionsSummarizedUntil: extra.sessionsSummarizedUntil } : {}),
      ...(output.errorCode ? { errorCode: output.errorCode } : {}),
    });
  }

  /**
   * 取用于摘要的会话消息。
   *
   * <p>基于原始 `getEntries()` 而不是 `buildContextEntries()`：后者在 compaction
   * 之后会丢弃被折叠的消息，导致长会话反而无法产生记忆。</p>
   *
   * @param manager 会话管理器
   * @param limit 最多取用的消息条数，保留最近部分
   */
  private sessionHistory(manager: SessionManager, limit: number): MessageView[] {
    const out: MessageView[] = [];
    for (const entry of manager.getEntries() as any[]) {
      if (entry.type !== "message") {
        continue;
      }
      const role = entry.message?.role;
      if (role !== "user" && role !== "assistant") {
        continue;
      }
      out.push({ id: entry.id, role, content: entry.message?.content, timestamp: entry.message?.timestamp });
    }
    return limit > 0 ? out.slice(-limit) : out;
  }

  /**
   * 统计会话内 user 消息的绝对数量。
   *
   * <p>基于 `getEntries()` 而不是 `buildContextEntries()`：后者会因 compaction
   * 丢弃被折叠的旧消息，导致计数回落、轮次阈值永远达不到。</p>
   */
  private userCount(manager: SessionManager): number {
    let users = 0;
    for (const entry of manager.getEntries() as any[]) {
      if (entry.type === "message" && entry.message?.role === "user") {
        users += 1;
      }
    }
    return users;
  }

  private readSessionState(manager: SessionManager): SessionMemoryState {
    let state: SessionMemoryState = { turnBaseline: 0, aboveThreshold: false };
    for (const entry of manager.getEntries() as any[]) {
      if (entry.type === "custom" && entry.customType === SESSION_STATE_TYPE) {
        state = { ...state, ...(entry.data as SessionMemoryState) };
      }
    }
    return state;
  }

  private writeSessionState(manager: SessionManager, state: SessionMemoryState): void {
    manager.appendCustomEntry(SESSION_STATE_TYPE, state);
  }
}

/** 记忆键：同一 Agent 下按用户隔离。 */
function memoryKey(agent: string, owner: string): string {
  return `${agent}\u0000${owner}`;
}

/** 把消息序列化为整理用的摘要输入：只保留文本，丢弃工具细节。 */
function digestOf(messages: MessageView[]): string {  const lines: string[] = [];
  for (const message of messages) {
    const text = textOf(message.content);
    if (!text) {
      continue;
    }
    lines.push(`${message.role === "user" ? "User" : "Assistant"}: ${text}`);
  }
  return lines.join("\n").trim();
}

function textOf(content: unknown): string {
  if (typeof content === "string") {
    return content.trim();
  }
  if (!Array.isArray(content)) {
    return "";
  }
  return content
    .filter((block: any) => block?.type === "text" && typeof block.text === "string")
    .map((block: any) => String(block.text).trim())
    .filter((text: string) => text.length > 0)
    .join("\n");
}

function truncateBytes(text: string, maxBytes: number): string {
  if (Buffer.byteLength(text) <= maxBytes) {
    return text;
  }
  // 保留最近的对话，更接近当前状态。
  const buffer = Buffer.from(text, "utf8");
  return buffer.subarray(buffer.length - maxBytes).toString("utf8");
}
