import { describe, expect, it } from "vitest";
import { existsSync, mkdirSync, mkdtempSync, readdirSync, rmSync, writeFileSync } from "node:fs";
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
import { NexusAi, DEFAULT_TENANT_ID, createNexusAi, resolveTenantScope } from "../src/index.js";
import { writeConfig } from "./helpers.js";

/** 造一个带完整配置的根目录，配置放在 root/config 供所有租户共享。 */
function seedRoot(memoryEnabled = false): string {
  const root = mkdtempSync(join(tmpdir(), "nexus-tenant-"));
  writeConfig(root, {
    "config/runtime.yaml": "kind: Runtime\nmetadata: {name: default}\nspec: {maxTurns: 2}\n",
    "config/conf.d/10-provider.yaml":
      "kind: Provider\nmetadata: {name: p}\nspec: {type: openai, baseUrl: http://localhost:1/v1, apiKey: {fromEnv: TEST_KEY}}\n",
    "config/conf.d/20-model.yaml":
      "kind: Model\nmetadata: {name: m}\nspec: {provider: p, modelId: test-model, contextWindow: 100000}\n",
    "config/conf.d/30-agent.yaml": [
      "kind: AgentProfile",
      "metadata: {name: assistant}",
      "spec:",
      "  model: m",
      "  systemPrompt: You are a test assistant.",
      `  memory: {enabled: ${memoryEnabled}}`,
    ].join("\n"),
  });
  return root;
}

/** 为一个租户构造完整的运行栈。 */
async function tenantRuntime(root: string, tenantId: string) {
  const scope = resolveTenantScope(root, tenantId);
  mkdirSync(scope.dataDir, { recursive: true });
  for (const dir of ["sessions", "memory", "audit", "workspace", "trash", "tmp", "logs"]) {
    mkdirSync(join(scope.dataDir, dir), { recursive: true });
  }
  const snapshot = await loadConfig({ configDir: join(root, "config"), allowSymlinks: false });
  const faux = fauxProvider({ models: [{ id: "test-model" }] });
  const models = createModels();
  models.setProvider(faux.provider);
  faux.setResponses([fauxAssistantMessage("ok"), fauxAssistantMessage("ok")]);
  const secrets = new EnvSecrets(scope.dataDir, process.env, [scope.root]);
  const registry = new ModelRegistry(snapshot, secrets, models, faux.getModel("test-model")!);
  const sessions = new SessionStore(join(scope.dataDir, "sessions"), join(scope.dataDir, "workspace"));
  const memory = new MemoryManager({
    store: new MemoryStore(join(scope.dataDir, "memory")),
    sessions,
    snapshot,
    models: registry,
  });
  const runs = new RunManager({ snapshot, sessions, models: registry, secrets, dataDir: scope.dataDir, memory });
  const ai = new NexusAi(
    "test",
    snapshot.version,
    snapshot,
    sessions,
    runs,
    { byServer: new Map(), close: async () => {} } as any,
    memory,
  );
  return { ai, scope, sessions, cleanup: () => rmSync(root, { recursive: true, force: true }) };
}

describe("tenant scope resolution", () => {
  it("puts data under root/<tenantId> and keeps root for secrets", () => {
    const scope = resolveTenantScope("/srv/nexus-ai", "acme");
    expect(scope.root).toBe("/srv/nexus-ai");
    expect(scope.tenantId).toBe("acme");
    expect(scope.dataDir).toBe("/srv/nexus-ai/acme");
  });

  it("falls back to the default tenant when tenantId is absent", () => {
    const scope = resolveTenantScope("/srv/nexus-ai", undefined);
    expect(scope.tenantId).toBe(DEFAULT_TENANT_ID);
    expect(scope.dataDir).toBe(join("/srv/nexus-ai", DEFAULT_TENANT_ID));
  });

  it("rejects tenant ids that could escape the root", () => {
    expect(() => resolveTenantScope("/srv/nexus-ai", "..")).toThrow("invalid_tenant_id");
    expect(() => resolveTenantScope("/srv/nexus-ai", "../etc")).toThrow("invalid_tenant_id");
    expect(() => resolveTenantScope("/srv/nexus-ai", "a/b")).toThrow("invalid_tenant_id");
    expect(() => resolveTenantScope("/srv/nexus-ai", "a\\b")).toThrow("invalid_tenant_id");
    // 空串/空白视为「未指定」，落到默认租户而不是报错。
    expect(resolveTenantScope("/srv/nexus-ai", "").tenantId).toBe(DEFAULT_TENANT_ID);
    expect(resolveTenantScope("/srv/nexus-ai", "   ").tenantId).toBe(DEFAULT_TENANT_ID);
  });
});

describe("tenant physical isolation", () => {
  it("keeps each tenant's sessions in its own directory", async () => {
    const root = seedRoot();
    // 密钥放在根目录，两个租户共享读取。
    writeFileSync(join(root, "secrets.env"), "TEST_KEY=shared\n");
    const acme = await tenantRuntime(root, "acme");
    const globex = await tenantRuntime(root, "globex");
    try {
      const a = acme.ai.createSession({ agent: "assistant", owner: "alice" });
      await acme.ai.run({ sessionId: a.id, owner: "alice", input: "hi" });
      const b = globex.ai.createSession({ agent: "assistant", owner: "alice" });
      await globex.ai.run({ sessionId: b.id, owner: "alice", input: "hi" });

      // 两个租户各有独立的 sessions 目录，文件不共享。
      expect(readdirSync(join(root, "acme", "sessions"))).toHaveLength(1);
      expect(readdirSync(join(root, "globex", "sessions"))).toHaveLength(1);

      // 同名用户在不同租户下互不可见。
      expect(await acme.ai.getSession(b.id, "alice")).toBeUndefined();
      expect(await globex.ai.getSession(a.id, "alice")).toBeUndefined();
      expect((await acme.ai.listSessions("alice")).map((s) => s.id)).toEqual([a.id]);
      expect((await globex.ai.listSessions("alice")).map((s) => s.id)).toEqual([b.id]);
    } finally {
      acme.cleanup();
      globex.cleanup();
    }
  });

  it("reads secrets from the shared root when the tenant dir has none", async () => {
    const root = seedRoot();
    try {
      // 密钥只放在根目录：跨租户共享。
      writeFileSync(join(root, "secrets.env"), "TEST_KEY=from-root\n");
      const acme = await tenantRuntime(root, "acme");
      try {
        expect(acme.scope.dataDir).toBe(join(root, "acme"));
        expect(existsSync(join(root, "acme", "secrets.env"))).toBe(false);
        // 租户目录没有 secrets.env 时，从上一层读到。
        const secrets = new EnvSecrets(acme.scope.dataDir, {}, [acme.scope.root]);
        expect(secrets.get("TEST_KEY")).toBe("from-root");
      } finally {
        acme.cleanup();
      }
    } finally {
      if (existsSync(root)) {
        rmSync(root, { recursive: true, force: true });
      }
    }
  });

  it("lets a tenant override a shared secret without touching the root file", async () => {
    const root = seedRoot();
    const home = process.env.HOME;
    try {
      writeFileSync(join(root, "secrets.env"), "TEST_KEY=from-root\nSHARED=keep\n");
      mkdirSync(join(root, "acme"), { recursive: true });
      writeFileSync(join(root, "acme", "secrets.env"), "TEST_KEY=from-tenant\n");

      const secrets = new EnvSecrets(join(root, "acme"), {}, [root]);
      // 租户覆盖覆盖根层；未覆盖的键回落根层。
      expect(secrets.get("TEST_KEY")).toBe("from-tenant");
      expect(secrets.get("SHARED")).toBe("keep");
      expect(home).toBeDefined();
    } finally {
      rmSync(root, { recursive: true, force: true });
    }
  });

  it("creates per-tenant subdirectories via createNexusAi", async () => {
    const root = seedRoot();
    try {
      writeFileSync(join(root, "secrets.env"), "TEST_KEY=k\n");
      const ai = await createNexusAi({ dataDir: root, tenantId: "acme" });
      try {
        for (const dir of ["sessions", "memory", "audit", "workspace", "trash", "tmp", "logs"]) {
          expect(existsSync(join(root, "acme", dir)), `${dir} under tenant`).toBe(true);
        }
        // 根目录只保留跨租户共享内容，不产生 sessions 等运行态目录。
        expect(existsSync(join(root, "sessions"))).toBe(false);
      } finally {
        await ai.close();
      }
    } finally {
      rmSync(root, { recursive: true, force: true });
    }
  });

  it("uses the default tenant directory when tenantId is omitted", async () => {
    const root = seedRoot();
    try {
      writeFileSync(join(root, "secrets.env"), "TEST_KEY=k\n");
      const ai = await createNexusAi({ dataDir: root });
      try {
        const tenantDir = join(root, DEFAULT_TENANT_ID);
        for (const dir of ["sessions", "memory", "audit", "workspace", "trash", "tmp", "logs"]) {
          expect(existsSync(join(tenantDir, dir)), `${dir} under default`).toBe(true);
        }
        // 关键：即使没有租户编号，也不在根目录平铺运行态数据。
        expect(existsSync(join(root, "sessions"))).toBe(false);
        expect(existsSync(join(root, "memory"))).toBe(false);
      } finally {
        await ai.close();
      }
    } finally {
      rmSync(root, { recursive: true, force: true });
    }
  });
});
