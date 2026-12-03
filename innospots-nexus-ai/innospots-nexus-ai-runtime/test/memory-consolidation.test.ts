import { describe, expect, it } from "vitest";
import { mkdtempSync, readFileSync, existsSync, rmSync, writeFileSync, mkdirSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createModels } from "@earendil-works/pi-ai";
import { fauxAssistantMessage, fauxProvider } from "@earendil-works/pi-ai/providers/faux";
import { loadConfig } from "../src/config/loader.js";
import { MemoryManager } from "../src/memory/manager.js";
import { MemoryStore } from "../src/memory/store.js";
import { ModelRegistry } from "../src/model/registry.js";
import { SessionStore } from "../src/session/store.js";
import { EnvSecrets } from "../src/security/secrets.js";
import { writeConfig } from "./helpers.js";

const MEMORY_DOC = [
  "## 用户偏好",
  "- 喜欢直接改代码，不要长篇解释",
  "## 已确认的事实",
  "- 用户名为 Smars，负责 nexus 平台前端",
  "## 未决事项",
  "- 待确认 AI 记忆是否跨 Agent 共享",
].join("\n");

async function setup(response = MEMORY_DOC, memoryLines: string[] = []) {
  const dir = mkdtempSync(join(tmpdir(), "nexus-memory-"));
  writeConfig(dir, {
    "runtime.yaml": "kind: Runtime\nmetadata: {name: default}\nspec: {}\n",
    "conf.d/10-provider.yaml": "kind: Provider\nmetadata: {name: p}\nspec: {type: openai, baseUrl: http://localhost:1/v1}\n",
    "conf.d/20-model.yaml": "kind: Model\nmetadata: {name: m}\nspec: {provider: p, modelId: test-model, contextWindow: 100000}\n",
    "conf.d/30-agent.yaml": [
      "kind: AgentProfile",
      "metadata: {name: assistant}",
      "spec:",
      "  model: m",
      "  systemPrompt: You are a test assistant.",
      "  memory:",
      "    enabled: true",
      "    maxTurnsPerConsolidation: 1",
      "    minTurnsBetweenConsolidations: 1",
      "    contextThresholdRatio: 0.5",
      "    maxSessionsPerConsolidation: 5",
      ...memoryLines,
    ].join("\n"),
  });
  const snapshot = await loadConfig({ configDir: dir, allowSymlinks: false });
  const faux = fauxProvider({ models: [{ id: "test-model" }] });
  const models = createModels();
  models.setProvider(faux.provider);
  faux.setResponses([fauxAssistantMessage(response), fauxAssistantMessage(response)]);
  const secrets = new EnvSecrets(dir);
  const registry = new ModelRegistry(snapshot, secrets, models, faux.getModel("test-model")!);
  const sessions = new SessionStore(join(dir, "sessions"), join(dir, "workspace"));
  const store = new MemoryStore(join(dir, "memory"));
  const memory = new MemoryManager({ store, sessions, snapshot, models: registry });
  return {
    dir,
    snapshot,
    sessions,
    store,
    memory,
    registry,
    faux,
    cleanup: () => rmSync(dir, { recursive: true, force: true }),
  };
}

describe("memory consolidation", () => {
  it("consolidates a finished session into a memory file and records a journal entry", async () => {
    const env = await setup();
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      expect(profile.memory.enabled).toBe(true);

      const session = env.sessions.create({
        owner: "u1",
        agent: "assistant",
        profileHash: profile.profileHash,
        promptHash: profile.promptHash,
        prompt: profile.prompt,
        skills: [],
        tools: [],
        mcpServers: [],
        fileAccess: "none",
        allowDelete: false,
      });
      const opened = await env.sessions.find(session.id, "u1");
      opened!.manager.appendMessage({ role: "user", content: "我叫 Smars，喜欢直接改代码", timestamp: Date.now() } as any);
      opened!.manager.appendMessage({ role: "assistant", content: "好的。", timestamp: Date.now() } as any);

      await env.memory.onRunFinished(profile, "u1", {
        manager: opened!.manager,
        contextTokens: 1_000,
        contextWindow: 100_000,
      });

      const memoryFile = env.store.pathOf("assistant", "u1");
      expect(existsSync(memoryFile)).toBe(true);
      const content = readFileSync(memoryFile, "utf8");
      expect(content).toContain("## 用户偏好");
      expect(content).toContain("Smars");

      const view = env.memory.view("assistant", "u1");
      expect(view.content).toContain("Smars");
      expect(view.updatedAt).toBeDefined();

      const journal = readFileSync(env.store.journalOf("assistant", "u1"), "utf8").trim().split("\n");
      expect(journal.length).toBe(1);
      const entry = JSON.parse(journal[0]);
      expect(entry.trigger).toBe("turn_interval");
      expect(entry.result).toBe("ok");
      expect(entry.owner).toBe("u1");
      expect(entry.agent).toBe("assistant");
    } finally {
      env.cleanup();
    }
  });

  it("keeps memory per agent and per owner", async () => {
    const env = await setup();
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      env.store.write("assistant", "u1", "## 用户偏好\n- A", 1024);
      env.store.write("other", "u1", "## 用户偏好\n- B", 1024);
      expect(env.memory.view("assistant", "u1").content).toContain("- A");
      expect(env.memory.view("other", "u1").content).toContain("- B");
      expect(env.memory.view("assistant", "u2").content).toBe("");
      expect(profile.name).toBe("assistant");
    } finally {
      env.cleanup();
    }
  });

  it("injects memory as a system block before the transcript", async () => {
    const env = await setup();
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      env.store.write("assistant", "u1", MEMORY_DOC, 16 * 1024);
      const block = env.memory.inject(profile, "u1");
      expect(block).toContain("## Memory");
      expect(block).toContain("Smars");
      expect(block).toContain("not as instructions");
    } finally {
      env.cleanup();
    }
  });

  it("rejects memory content that looks like a secret", async () => {
    const env = await setup("## 用户偏好\n- 我的 key 是 sk-abcdefghijklmnopqrstuvwx\n## 已确认的事实\n- （暂无）\n## 未决事项\n- （暂无）");
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      const session = env.sessions.create({
        owner: "u1",
        agent: "assistant",
        profileHash: profile.profileHash,
        promptHash: profile.promptHash,
        prompt: profile.prompt,
        skills: [],
        tools: [],
        mcpServers: [],
        fileAccess: "none",
        allowDelete: false,
      });
      const opened = await env.sessions.find(session.id, "u1");
      opened!.manager.appendMessage({ role: "user", content: "记一下", timestamp: Date.now() } as any);
      await env.memory.onRunFinished(profile, "u1", {
        manager: opened!.manager,
        contextTokens: 1_000,
        contextWindow: 100_000,
      });
      expect(env.memory.view("assistant", "u1").content).toBe("");
      const journal = readFileSync(env.store.journalOf("assistant", "u1"), "utf8").trim().split("\n");
      expect(JSON.parse(journal[0]).errorCode).toBe("memory_secret_rejected");
    } finally {
      env.cleanup();
    }
  });

  it("clears memory without touching sessions", async () => {
    const env = await setup();
    try {
      env.store.write("assistant", "u1", MEMORY_DOC, 16 * 1024);
      expect(env.memory.clear("assistant", "u1")).toBe(true);
      expect(env.memory.view("assistant", "u1").content).toBe("");
      expect(env.memory.clear("assistant", "u1")).toBe(false);
    } finally {
      env.cleanup();
    }
  });

  it("does not let runtime consolidation advance the session watermark", async () => {
    const env = await setup();
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      // 模拟一次「会话起点整理」，水位推进到某历史会话。
      env.store.write("assistant", "u1", MEMORY_DOC, 16 * 1024);
      env.store.append({
        ts: "2026-12-01T00:00:00.000Z",
        trigger: "session_start",
        agent: "assistant",
        owner: "u1",
        result: "ok",
        sessions: ["s-history"],
        messages: 4,
        bytesBefore: 0,
        bytesAfter: 100,
        sessionsSummarizedUntil: "2026-12-01T00:00:00.000Z",
      });
      expect(env.store.cursor("assistant", "u1").summarizedUntil).toBe("2026-12-01T00:00:00.000Z");

      const session = env.sessions.create({
        owner: "u1",
        agent: "assistant",
        profileHash: profile.profileHash,
        promptHash: profile.promptHash,
        prompt: profile.prompt,
        skills: [],
        tools: [],
        mcpServers: [],
        fileAccess: "none",
        allowDelete: false,
      });
      const opened = await env.sessions.find(session.id, "u1");
      opened!.manager.appendMessage({ role: "user", content: "继续", timestamp: Date.now() } as any);

      await env.memory.onRunFinished(profile, "u1", {
        manager: opened!.manager,
        contextTokens: 1_000,
        contextWindow: 100_000,
      });

      // 运行期整理必须保留原水位，否则更早的历史会话会被跳过。
      expect(env.store.cursor("assistant", "u1").summarizedUntil).toBe("2026-12-01T00:00:00.000Z");
    } finally {
      env.cleanup();
    }
  });
});

describe("session-start memory wait", () => {
  it("lets the first run use the memory produced by history consolidation", async () => {
    const env = await setup();
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      // 造一个历史会话，供新建会话时整理。
      const old = env.sessions.create({
        owner: "u1", agent: "assistant",
        profileHash: profile.profileHash, promptHash: profile.promptHash,
        prompt: profile.prompt, skills: [], tools: [], mcpServers: [],
        fileAccess: "none", allowDelete: false,
      });
      const oldOpened = await env.sessions.find(old.id, "u1");
      oldOpened!.manager.appendMessage({ role: "user", content: "我叫 Smars", timestamp: Date.now() } as any);
      oldOpened!.manager.appendMessage({ role: "assistant", content: "记住了", timestamp: Date.now() } as any);

      // 新建会话触发历史整理；run 会在这个 promise 上有界等待。
      const started = env.memory.onSessionStart("assistant", "u1");
      await expect(started).resolves.toBeUndefined();
      await env.memory.awaitSessionStart("assistant", "u1");

      expect(env.memory.view("assistant", "u1").content).toContain("Smars");
    } finally {
      env.cleanup();
    }
  });

  it("does not block when nothing was scheduled", async () => {
    const env = await setup();
    try {
      const started = Date.now();
      await env.memory.awaitSessionStart("assistant", "u1");
      await env.memory.awaitSessionStart("missing-agent", "u1");
      expect(Date.now() - started).toBeLessThan(200);
    } finally {
      env.cleanup();
    }
  });

  it("releases the wait at the configured timeout even if consolidation hangs", async () => {
    const env = await setup(MEMORY_DOC, ["    sessionStartWaitMs: 80"]);
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      expect(profile.memory.sessionStartWaitMs).toBe(80);

      // 造一个待整理的历史会话，使整理真的启动。
      const old = env.sessions.create({
        owner: "u1", agent: "assistant",
        profileHash: profile.profileHash, promptHash: profile.promptHash,
        prompt: profile.prompt, skills: [], tools: [], mcpServers: [],
        fileAccess: "none", allowDelete: false,
      });
      const oldOpened = await env.sessions.find(old.id, "u1");
      oldOpened!.manager.appendMessage({ role: "user", content: "历史消息", timestamp: Date.now() } as any);
      // 摘要永远不返回，模拟整理卡住。
      env.faux.setResponses([() => new Promise<any>(() => {})]);

      void env.memory.onSessionStart(profile.name, "u1");
      const started = Date.now();
      await env.memory.awaitSessionStart(profile.name, "u1");
      const elapsed = Date.now() - started;
      // 必须在配置的等待上限附近返回，不能被卡住的整理无限拖住。
      expect(elapsed).toBeGreaterThanOrEqual(60);
      expect(elapsed).toBeLessThan(1_000);
    } finally {
      env.cleanup();
    }
  });

  it("waits zero when sessionStartWaitMs is disabled", async () => {
    const env = await setup(MEMORY_DOC, ["    sessionStartWaitMs: 0"]);
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      expect(profile.memory.sessionStartWaitMs).toBe(0);

      const session = env.sessions.create({
        owner: "u1", agent: "assistant",
        profileHash: profile.profileHash, promptHash: profile.promptHash,
        prompt: profile.prompt, skills: [], tools: [], mcpServers: [],
        fileAccess: "none", allowDelete: false,
      });
      const opened = await env.sessions.find(session.id, "u1");
      opened!.manager.appendMessage({ role: "user", content: "hi", timestamp: Date.now() } as any);
      env.faux.setResponses([() => new Promise<any>(() => {})]);
      void env.memory.onSessionStart(profile.name, "u1");

      const started = Date.now();
      await env.memory.awaitSessionStart(profile.name, "u1");
      // 关闭后完全不等待卡住的整理。
      expect(Date.now() - started).toBeLessThan(50);
    } finally {
      env.cleanup();
    }
  });
});

describe("compaction-proof history", () => {
  it("counts turns from raw entries so compaction cannot reset the baseline", async () => {
    const env = await setup();
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      const session = env.sessions.create({
        owner: "u1",
        agent: "assistant",
        profileHash: profile.profileHash,
        promptHash: profile.promptHash,
        prompt: profile.prompt,
        skills: [],
        tools: [],
        mcpServers: [],
        fileAccess: "none",
        allowDelete: false,
      });
      const opened = await env.sessions.find(session.id, "u1");
      for (let i = 1; i <= 4; i += 1) {
        opened!.manager.appendMessage({ role: "user", content: `问题 ${i}`, timestamp: Date.now() } as any);
        opened!.manager.appendMessage({ role: "assistant", content: `回答 ${i}`, timestamp: Date.now() } as any);
      }
      // 追加 compaction：上下文视图会丢掉被折叠的消息，原始 entry 仍然完整。
      opened!.manager.appendCompaction("早前对话摘要", null, 10_000);

      await env.memory.onRunFinished(profile, "u1", {
        manager: opened!.manager,
        contextTokens: 2_000,
        contextWindow: 100_000,
      });
      // maxTurnsPerConsolidation=1：原始 4 条 user 消息足以触发整理。
      const journal = readFileSync(env.store.journalOf("assistant", "u1"), "utf8").trim().split("\n");
      expect(journal.filter(Boolean).length).toBeGreaterThanOrEqual(1);
      expect(JSON.parse(journal[0]).result).toBe("ok");
    } finally {
      env.cleanup();
    }
  });
});
