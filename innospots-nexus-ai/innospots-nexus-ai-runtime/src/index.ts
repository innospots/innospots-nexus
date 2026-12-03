import { mkdirSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";

import { loadConfig, type ConfigSnapshot } from "./config/loader.js";
import { RunManager, type RuntimeEvent } from "./agent/run-manager.js";
import { MemoryManager } from "./memory/manager.js";
import { MemoryStore, type MemoryView } from "./memory/store.js";
import { ModelRegistry } from "./model/registry.js";
import { SessionStore, type MessageView, type SessionSnapshot, type SessionSummary } from "./session/store.js";
import { EnvSecrets } from "./security/secrets.js";
import { connectMcp, type McpTools } from "./tool/mcp.js";

export type { RuntimeEvent } from "./agent/run-manager.js";
export type { MemoryView } from "./memory/store.js";
export type { MessageView, SessionSnapshot, SessionSummary } from "./session/store.js";

/** SDK 初始化参数。 */
export interface NexusAiOptions {
  /**
   * 状态根目录。
   *
   * <p>目录结构约定（见 `docs/ai-runtime-storage.md`）：</p>
   * <pre>
   * root/
   * ├── secrets.env          # 全局密钥，跨租户共享
   * ├── config/              # 全局 YAML 配置
   * └── &lt;tenantId&gt;/          # 每租户一个子目录（缺省为 default）
   *     ├── sessions/
   *     ├── memory/
   *     ├── audit/
   *     ├── workspace/
   *     ├── trash/  tmp/  logs/
   * </pre>
   *
   * <p>租户隔离通过目录实现，不需要改动 SessionManager 的加载逻辑：
   * 每个租户拥有独立的 `sessions` 与 `memory` 目录。</p>
   */
  dataDir: string;
  /**
   * 当前实例所属租户。
   *
   * <p>传入后所有运行态数据落在 `<dataDir>/<tenantId>/`，密钥仍从
   * `<dataDir>/secrets.env` 读取。缺省（`undefined`）时使用默认租户
   * `<dataDir>/default/`。</p>
   */
  tenantId?: string;
  /** YAML 配置目录；默认为 `<dataDir>/config`。 */
  configDir?: string;
  /** 可选 ConfigSource HTTP 地址，优先于本地 YAML。 */
  configUrl?: string;
  /** 覆盖版本号；默认读取 package.json。 */
  version?: string;
}

/** 对外暴露的 Agent 摘要。 */
export interface PublicAgent {
  name: string;
  displayName?: string;
  description?: string;
  model: string;
  capabilities: string[];
  fileAccess: string;
  skills: string[];
}

/** 创建会话参数。 */
export interface CreateSessionInput {
  agent: string;
  owner: string;
  title?: string;
}

/** 运行参数。 */
export interface RunInput {
  sessionId: string;
  owner: string;
  input: string;
  onEvent?: (event: RuntimeEvent) => void | Promise<void>;
}

/** run 状态视图。 */
export interface RunView {
  runId: string;
  sessionId: string;
  owner: string;
  status: "running" | "succeeded" | "aborted" | "failed";
  startedAt: number;
  finishedAt?: number;
  usage?: unknown;
  error?: { code: string; message: string };
}

/**
 * Nexus AI SDK。
 *
 * <p>不启动 HTTP 服务，不读取 loopback 端口；鉴权、SSE 与路由由宿主的 BFF 负责。</p>
 */
export class NexusAi {
  readonly version: string;
  readonly configVersion: string;
  private readonly snapshot: ConfigSnapshot;
  private readonly sessions: SessionStore;
  private readonly runs: RunManager;
  private readonly mcp: McpTools;
  private readonly memory: MemoryManager;

  constructor(
    version: string,
    configVersion: string,
    snapshot: ConfigSnapshot,
    sessions: SessionStore,
    runs: RunManager,
    mcp: McpTools,
    memory: MemoryManager,
  ) {
    this.version = version;
    this.configVersion = configVersion;
    this.snapshot = snapshot;
    this.sessions = sessions;
    this.runs = runs;
    this.mcp = mcp;
    this.memory = memory;
  }

  /** 列出已启用的 Agent。 */
  listAgents(): PublicAgent[] {
    return [...this.snapshot.agents.values()]
      .filter((agent) => agent.enabled)
      .map((agent) => ({
        name: agent.name,
        displayName: agent.displayName,
        description: agent.description,
        model: agent.model,
        capabilities: ["text", "tool"],
        fileAccess: agent.fileAccess,
        skills: agent.skills,
      }));
  }

  /** 创建会话。 */
  createSession(input: CreateSessionInput): SessionSnapshot {
    if (!input.owner || !input.owner.trim()) throw new Error("owner_required");
    const profile = this.snapshot.agents.get(input.agent);
    if (!profile || !profile.enabled) throw new Error("agent_not_found");
    const fileRoot = profile.fileRoot ? this.snapshot.fileRoots.get(profile.fileRoot) : undefined;
    const session = this.sessions.create({
      owner: input.owner,
      agent: profile.name,
      title: input.title,
      profileHash: profile.profileHash,
      promptHash: profile.promptHash,
      prompt: profile.prompt,
      skills: profile.skills,
      tools: profile.tools,
      mcpServers: profile.mcpServers,
      fileRoot: profile.fileRoot,
      fileRootPath: fileRoot?.path,
      fileAccess: profile.fileAccess,
      allowDelete: profile.allowDelete,
    });
    // 新会话不阻塞创建：历史会话整理在后台进行，失败不影响会话本身。
    void this.memory.onSessionStart(profile.name, input.owner);
    return session;
  }

  /** 列出某用户的会话。 */
  listSessions(owner: string): Promise<SessionSummary[]> {
    return this.sessions.list(owner);
  }

  /** 读取会话。 */
  async getSession(id: string, owner: string): Promise<SessionSnapshot | undefined> {
    return (await this.sessions.find(id, owner))?.snapshot;
  }

  /** 删除会话。 */
  async deleteSession(id: string, owner: string): Promise<boolean> {
    const opened = await this.sessions.find(id, owner);
    if (!opened) return false;
    this.sessions.delete(opened);
    return true;
  }

  /** 读取会话历史。 */
  async listMessages(id: string, owner: string, limit = 50): Promise<MessageView[]> {
    const opened = await this.sessions.find(id, owner);
    if (!opened) throw new Error("session_not_found");
    return this.sessions.history(opened, limit);
  }

  /** 执行一次对话。 */
  run(input: RunInput): ReturnType<RunManager["run"]> {
    return this.runs.run(input.sessionId, input.owner, input.input, async (event) => {
      await input.onEvent?.(event);
    });
  }

  /** 读取 run 状态。 */
  getRun(runId: string): RunView | undefined {
    const run = this.runs.get(runId);
    if (!run) return undefined;
    return {
      runId: run.runId,
      sessionId: run.sessionId,
      owner: run.owner,
      status: run.status,
      startedAt: run.startedAt,
      finishedAt: run.finishedAt,
      usage: run.usage,
      error: run.error,
    };
  }

  /** 取消 run。 */
  cancelRun(runId: string): boolean {
    return this.runs.cancel(runId);
  }

  /**
   * 读取某 Agent 对某用户的记忆。
   *
   * @param agent AgentProfile 名称
   * @param owner 已认证用户标识
   * @returns 记忆视图；从未整理时 `content` 为空字符串
   */
  getMemory(agent: string, owner: string): MemoryView {
    if (!owner || !owner.trim()) throw new Error("owner_required");
    return this.memory.view(agent, owner);
  }

  /**
   * 清空某 Agent 对某用户的记忆。
   *
   * <p>只删除记忆文件与 journal，不影响任何会话。</p>
   *
   * @returns 是否实际删除了内容
   */
  clearMemory(agent: string, owner: string): boolean {
    if (!owner || !owner.trim()) throw new Error("owner_required");
    return this.memory.clear(agent, owner);
  }

  /** 等待后台记忆整理完成；主要用于测试与优雅关闭。 */
  async flushMemory(): Promise<void> {
    await this.memory.idle();
  }

  /** 关闭 MCP 连接。 */
  async close(): Promise<void> {
    await this.memory.idle();
    await this.mcp.close();
  }
}

/**
 * `<dataDir>` 下由 SDK 预创建的子目录。
 *
 * <p>这是「启动即创建」的唯一真源；`docs/ai-runtime-storage.md` 的
 * 2.2 节必须与本列表保持一致，`test/layout.test.ts` 会校验两者同步。</p>
 */
export const DATA_SUBDIRS = [
  "sessions",
  "memory",
  "audit",
  "workspace",
  "trash",
  "tmp",
  "logs",
] as const;

/**
 * 未指定租户时使用的默认租户编号。
 *
 * <p>所有运行态数据都必须落在某个租户目录下，不存在「根目录平铺」形态；
 * 这样新增租户时不需要改动任何已存在的路径语义。</p>
 */
export const DEFAULT_TENANT_ID = "default";

/**
 * 租户作用域。
 *
 * <p>所有运行态数据落在 `<root>/<tenantId>/`；密钥与全局配置留在 `<root>/`，
 * 跨租户共享。未指定租户时使用 {@link DEFAULT_TENANT_ID}。</p>
 */
export interface TenantScope {
  /** 状态根目录（含 `secrets.env`）。 */
  root: string;
  /** 实际生效的租户 id；未指定时为 {@link DEFAULT_TENANT_ID}。 */
  tenantId: string;
  /** 该租户的运行态数据目录，恒为 `<root>/<tenantId>`。 */
  dataDir: string;
}

/**
 * 解析租户目录布局。
 *
 * @param root 用户传入的根目录
 * @param tenantId 可选租户 id；缺省或空白时使用 {@link DEFAULT_TENANT_ID}
 * @returns 解析后的作用域路径
 */
export function resolveTenantScope(root: string, tenantId?: string): TenantScope {
  const resolvedRoot = resolve(root);
  const tenant = tenantId?.trim() || DEFAULT_TENANT_ID;
  if (!/^[A-Za-z0-9._-]+$/.test(tenant)) {
    throw new Error(`invalid_tenant_id: ${tenantId}`);
  }
  if (tenant === "." || tenant === "..") {
    throw new Error(`invalid_tenant_id: ${tenantId}`);
  }
  return { root: resolvedRoot, tenantId: tenant, dataDir: join(resolvedRoot, tenant) };
}

/**
 * 创建 Nexus AI SDK 实例。
 *
 * @param options 数据与配置目录、可选租户
 * @returns SDK 实例
 */
export async function createNexusAi(options: NexusAiOptions): Promise<NexusAi> {
  const scope = resolveTenantScope(options.dataDir, options.tenantId);
  const dataDir = scope.dataDir;
  mkdirSync(dataDir, { recursive: true });
  for (const dir of DATA_SUBDIRS) {
    mkdirSync(join(dataDir, dir), { recursive: true });
  }
  const configDir = resolve(options.configDir ?? join(scope.root, "config"));
  const snapshot = await loadConfig({
    configDir,
    configUrl: options.configUrl,
    allowSymlinks: false,
  });
  // 密钥优先租户目录，回落到根目录；根目录是跨租户共享密钥的位置。
  const secrets = new EnvSecrets(dataDir, process.env, scope.tenantId ? [scope.root] : []);
  const sessions = new SessionStore(join(dataDir, "sessions"), join(dataDir, "workspace"));
  const models = new ModelRegistry(snapshot, secrets);
  const version = options.version ?? readVersion();
  const mcp = await connectMcp(snapshot, secrets, version);
  const memory = new MemoryManager({
    store: new MemoryStore(join(dataDir, "memory")),
    sessions,
    snapshot,
    models,
  });
  const runs = new RunManager({
    snapshot,
    sessions,
    models,
    secrets,
    dataDir,
    mcpTools: mcp.byServer,
    memory,
  });
  return new NexusAi(version, snapshot.version, snapshot, sessions, runs, mcp, memory);
}

function readVersion(): string {
  try {
    const url = new URL("../package.json", import.meta.url);
    return JSON.parse(readFileSync(url, "utf8")).version;
  } catch {
    return "0.0.0";
  }
}
