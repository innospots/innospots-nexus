import { mkdirSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";

import { loadConfig, type ConfigSnapshot } from "./config/loader.js";
import { RunManager, type RuntimeEvent } from "./agent/run-manager.js";
import { ModelRegistry } from "./model/registry.js";
import { SessionStore, type MessageView, type SessionSnapshot, type SessionSummary } from "./session/store.js";
import { EnvSecrets } from "./security/secrets.js";
import { connectMcp, type McpTools } from "./tool/mcp.js";

export type { RuntimeEvent } from "./agent/run-manager.js";
export type { MessageView, SessionSnapshot, SessionSummary } from "./session/store.js";

/** SDK 初始化参数。 */
export interface NexusAiOptions {
  /** 状态根目录：sessions、workspace、logs、secrets 等。 */
  dataDir: string;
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

  constructor(
    version: string,
    configVersion: string,
    snapshot: ConfigSnapshot,
    sessions: SessionStore,
    runs: RunManager,
    mcp: McpTools,
  ) {
    this.version = version;
    this.configVersion = configVersion;
    this.snapshot = snapshot;
    this.sessions = sessions;
    this.runs = runs;
    this.mcp = mcp;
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
    return this.sessions.create({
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

  /** 关闭 MCP 连接。 */
  async close(): Promise<void> {
    await this.mcp.close();
  }
}

/**
 * 创建 Nexus AI SDK 实例。
 *
 * @param options 数据与配置目录
 * @returns SDK 实例
 */
export async function createNexusAi(options: NexusAiOptions): Promise<NexusAi> {
  const dataDir = resolve(options.dataDir);
  mkdirSync(dataDir, { recursive: true });
  for (const dir of ["sessions", "workspace", "logs", "tmp", "audit", "trash"]) {
    mkdirSync(join(dataDir, dir), { recursive: true });
  }
  const configDir = resolve(options.configDir ?? join(dataDir, "config"));
  const snapshot = await loadConfig({
    configDir,
    configUrl: options.configUrl,
    allowSymlinks: false,
  });
  const secrets = new EnvSecrets(dataDir);
  const sessions = new SessionStore(join(dataDir, "sessions"), join(dataDir, "workspace"));
  const models = new ModelRegistry(snapshot, secrets);
  const version = options.version ?? readVersion();
  const mcp = await connectMcp(snapshot, secrets, version);
  const runs = new RunManager({
    snapshot,
    sessions,
    models,
    secrets,
    dataDir,
    mcpTools: mcp.byServer,
  });
  return new NexusAi(version, snapshot.version, snapshot, sessions, runs, mcp);
}

function readVersion(): string {
  try {
    const url = new URL("../package.json", import.meta.url);
    return JSON.parse(readFileSync(url, "utf8")).version;
  } catch {
    return "0.0.0";
  }
}
