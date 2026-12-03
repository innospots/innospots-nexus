import { describe, expect, it } from "vitest";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createModels } from "@earendil-works/pi-ai";
import { fauxAssistantMessage, fauxProvider } from "@earendil-works/pi-ai/providers/faux";
import { loadConfig } from "../src/config/loader.js";
import { RunManager } from "../src/agent/run-manager.js";
import { MemoryManager } from "../src/memory/manager.js";
import { MemoryStore } from "../src/memory/store.js";
import { ModelRegistry } from "../src/model/registry.js";
import { SessionStore } from "../src/session/store.js";
import { EnvSecrets } from "../src/security/secrets.js";
import { NexusAi } from "../src/index.js";
import { writeConfig } from "./helpers.js";

/**
 * 会话隔离验证：不同用户在同一 dataDir 下共用一个 sessions 目录，
 * 但任何跨用户读取、写入、删除、列举都必须被拒绝。
 */
async function setup() {
  const dir = mkdtempSync(join(tmpdir(), "nexus-isolation-"));
  writeConfig(dir, {
    "config/runtime.yaml": "kind: Runtime\nmetadata: {name: default}\nspec: {maxTurns: 2}\n",
    "config/conf.d/10-provider.yaml":
      "kind: Provider\nmetadata: {name: p}\nspec: {type: openai, baseUrl: http://localhost:1/v1}\n",
    "config/conf.d/20-model.yaml":
      "kind: Model\nmetadata: {name: m}\nspec: {provider: p, modelId: test-model, contextWindow: 100000}\n",
    "config/conf.d/30-agent.yaml": [
      "kind: AgentProfile",
      "metadata: {name: assistant}",
      "spec:",
      "  model: m",
      "  systemPrompt: You are a test assistant.",
      "  memory: {enabled: false}",
    ].join("\n"),
  });
  const snapshot = await loadConfig({ configDir: join(dir, "config"), allowSymlinks: false });
  const faux = fauxProvider({ models: [{ id: "test-model" }] });
  const models = createModels();
  models.setProvider(faux.provider);
  faux.setResponses([fauxAssistantMessage("ok"), fauxAssistantMessage("ok"), fauxAssistantMessage("ok")]);
  const secrets = new EnvSecrets(dir);
  const registry = new ModelRegistry(snapshot, secrets, models, faux.getModel("test-model")!);
  const sessions = new SessionStore(join(dir, "sessions"), join(dir, "workspace"));
  const memory = new MemoryManager({ store: new MemoryStore(join(dir, "memory")), sessions, snapshot, models: registry });
  const runs = new RunManager({ snapshot, sessions, models: registry, secrets, dataDir: dir, memory });
  const ai = new NexusAi("test", snapshot.version, snapshot, sessions, runs, { byServer: new Map(), close: async () => {} } as any, memory);
  return { dir, ai, sessions, cleanup: () => rmSync(dir, { recursive: true, force: true }) };
}

describe("session isolation between users", () => {
  it("keeps one flat sessions dir while owners stay separate", async () => {
    const env = await setup();
    try {
      const a = env.ai.createSession({ agent: "assistant", owner: "alice" });
      const b = env.ai.createSession({ agent: "assistant", owner: "bob" });
      expect(a.id).not.toBe(b.id);

      // pi 在出现 user 消息前不把会话写入磁盘，list() 自然看不到；
      // 这里先各发一轮，才符合「已持久化」的真实场景。
      await env.ai.run({ sessionId: a.id, owner: "alice", input: "hi" });
      await env.ai.run({ sessionId: b.id, owner: "bob", input: "hi" });

      const alice = await env.ai.listSessions("alice");
      const bob = await env.ai.listSessions("bob");
      // 同一个 sessions 目录，但各自只看到自己的会话。
      expect(alice.map((s) => s.id)).toEqual([a.id]);
      expect(bob.map((s) => s.id)).toEqual([b.id]);
    } finally {
      env.cleanup();
    }
  });

  it("refuses cross-user read, message list, and delete", async () => {
    const env = await setup();
    try {
      const aliceSession = env.ai.createSession({ agent: "assistant", owner: "alice" });

      // bob 拿着 alice 的 sessionId 做任何事都必须失败。
      expect(await env.ai.getSession(aliceSession.id, "bob")).toBeUndefined();
      await expect(env.ai.listMessages(aliceSession.id, "bob")).rejects.toThrow("session_not_found");
      expect(await env.ai.deleteSession(aliceSession.id, "bob")).toBe(false);
      await expect(
        env.ai.run({ sessionId: aliceSession.id, owner: "bob", input: "偷看" }),
      ).rejects.toThrow("session_not_found");

      // alice 自己仍然可读，说明不是把会话搞坏了。
      expect((await env.ai.getSession(aliceSession.id, "alice"))?.owner).toBe("alice");
    } finally {
      env.cleanup();
    }
  });

  it("refuses cross-user access even while the session is cached in memory", async () => {
    const env = await setup();
    try {
      const aliceSession = env.ai.createSession({ agent: "assistant", owner: "alice" });
      // createSession 会把会话放进进程内缓存；命中缓存时也必须校验 owner。
      expect(await env.ai.getSession(aliceSession.id, "bob")).toBeUndefined();
      expect(await env.ai.getSession(aliceSession.id, "alice")).toBeDefined();
    } finally {
      env.cleanup();
    }
  });

  it("refuses cross-user access after the cache is dropped and file is reopened", async () => {
    const env = await setup();
    try {
      const aliceSession = env.ai.createSession({ agent: "assistant", owner: "alice" });
      // 先产生一条消息，让会话真正落到磁盘。
      await env.ai.run({ sessionId: aliceSession.id, owner: "alice", input: "hi" });

      // 新实例模拟进程重启：缓存为空，必须从 JSONL 重新读取并校验 owner。
      const freshStore = new (env.sessions.constructor as any)(
        join(env.dir, "sessions"),
        join(env.dir, "workspace"),
      );
      expect(await freshStore.find(aliceSession.id, "bob")).toBeUndefined();
      const own = await freshStore.find(aliceSession.id, "alice");
      expect(own?.snapshot.owner).toBe("alice");
    } finally {
      env.cleanup();
    }
  });

  it("treats a different owner string as a different user", async () => {
    const env = await setup();
    try {
      const s = env.ai.createSession({ agent: "assistant", owner: "alice" });
      // owner 是纯字符串比较：大小写或空白差异会导致读不到，这是预期行为。
      expect(await env.ai.getSession(s.id, "Alice")).toBeUndefined();
      expect(await env.ai.getSession(s.id, "alice ")).toBeUndefined();
    } finally {
      env.cleanup();
    }
  });
});
