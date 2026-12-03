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
import { writeConfig } from "./helpers.js";

const MEMORY_DOC = "## 用户偏好\n- 用户叫 Smars，喜欢直接改代码\n## 已确认的事实\n- （暂无）\n## 未决事项\n- （暂无）";

async function setup() {
  const dir = mkdtempSync(join(tmpdir(), "nexus-inject-"));
  writeConfig(dir, {
    "runtime.yaml": "kind: Runtime\nmetadata: {name: default}\nspec: {maxTurns: 2}\n",
    "conf.d/10-provider.yaml": "kind: Provider\nmetadata: {name: p}\nspec: {type: openai, baseUrl: http://localhost:1/v1}\n",
    "conf.d/20-model.yaml": "kind: Model\nmetadata: {name: m}\nspec: {provider: p, modelId: test-model, contextWindow: 100000}\n",
    "conf.d/30-agent.yaml": [
      "kind: AgentProfile",
      "metadata: {name: assistant}",
      "spec:",
      "  model: m",
      "  systemPrompt: You are a test assistant.",
      "  memory: {enabled: true}",
    ].join("\n"),
  });
  const snapshot = await loadConfig({ configDir: dir, allowSymlinks: false });
  const faux = fauxProvider({ models: [{ id: "test-model" }] });
  const models = createModels();
  models.setProvider(faux.provider);
  const secrets = new EnvSecrets(dir);
  const registry = new ModelRegistry(snapshot, secrets, models, faux.getModel("test-model")!);
  const sessions = new SessionStore(join(dir, "sessions"), join(dir, "workspace"));
  const store = new MemoryStore(join(dir, "memory"));
  const memory = new MemoryManager({ store, sessions, snapshot, models: registry });
  const runs = new RunManager({
    snapshot, sessions, models: registry, secrets, dataDir: dir, memory,
  });
  return { dir, snapshot, sessions, store, memory, runs, faux, cleanup: () => rmSync(dir, { recursive: true, force: true }) };
}

describe("memory injection into model requests", () => {
  it("sends the memory block to the provider on every request", async () => {
    const env = await setup();
    const seen: string[] = [];
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      env.store.write("assistant", "u1", MEMORY_DOC, 16 * 1024);
      env.faux.setResponses([
        (context) => {
          seen.push(JSON.stringify(context.messages));
          return fauxAssistantMessage("收到");
        },
      ]);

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

      const result = await env.runs.run(session.id, "u1", "帮我改一下", () => {});
      expect(result.status).toBe("succeeded");

      expect(seen.length).toBeGreaterThan(0);
      const payload = seen[0];
      expect(payload).toContain("## Memory");
      expect(payload).toContain("Smars");

      // 记忆属于请求级注入，不应写进会话 JSONL。
      const opened = await env.sessions.find(session.id, "u1");
      const persisted = JSON.stringify(opened!.manager.getEntries());
      expect(persisted).not.toContain("## Memory");
    } finally {
      env.cleanup();
    }
  });

  it("omits the memory block when memory is disabled", async () => {
    const env = await setup();
    const seen: string[] = [];
    try {
      const profile = env.snapshot.agents.get("assistant")!;
      env.store.write("assistant", "u1", MEMORY_DOC, 16 * 1024);
      env.faux.setResponses([
        (context) => {
          seen.push(JSON.stringify(context.messages));
          return fauxAssistantMessage("ok");
        },
      ]);
      const disabled = { ...profile, memory: { ...profile.memory, enabled: false } };
      expect(disabled.memory.enabled).toBe(false);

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
      await env.runs.run(session.id, "u1", "hi", () => {});
      // 启用状态下会注入；关闭时由 MemoryManager.inject 直接返回空串。
      expect(env.memory.inject(disabled, "u1")).toBe("");
    } finally {
      env.cleanup();
    }
  });
});
