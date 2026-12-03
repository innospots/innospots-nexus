import { appendFileSync, existsSync, mkdirSync, readFileSync, renameSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";

/**
 * 记忆整理触发原因。
 *
 * - `session_start`：新建会话时整理历史会话
 * - `context_threshold`：上下文占用超过阈值
 * - `turn_interval`：累计交互轮次达到阈值
 */
export type MemoryTrigger = "session_start" | "context_threshold" | "turn_interval";

/** 单次整理的执行结果。 */
export type MemoryResult = "ok" | "skipped" | "failed" | "overflow";

/** 记忆文件视图，供宿主只读展示。 */
export interface MemoryView {
  agent: string;
  owner: string;
  /** Markdown 记忆正文；无记忆时为空字符串。 */
  content: string;
  /** 最近一次成功整理时间（ISO 8601）；从未整理时为 undefined。 */
  updatedAt?: string;
  /** 已整理到的会话更新时间水位（ISO 8601）。 */
  summarizedUntil?: string;
}

/** 记忆状态游标，持久化在 journal 中。 */
export interface MemoryCursor {
  /** 已整理到的 `session.updatedAt` 水位。 */
  summarizedUntil?: string;
  /** 上次整理完成时间（ISO 8601）。 */
  lastConsolidatedAt?: string;
  /** 上次整理时的累计 user 消息数。 */
  lastTurnCount: number;
  /** 上次整理后是否仍处于超阈值区间；用于抑制重复整理。 */
  aboveThreshold: boolean;
}

/** journal 单行记录。 */
export interface MemoryJournalEntry {
  ts: string;
  trigger: MemoryTrigger;
  agent: string;
  owner: string;
  result: MemoryResult;
  sessions: string[];
  messages: number;
  bytesBefore: number;
  bytesAfter: number;
  /** 仅 `session_start` 触发时写入：本次已整理到的会话更新时间水位。 */
  sessionsSummarizedUntil?: string;
  errorCode?: string;
}

/**
 * 记忆存储。
 *
 * <p>每个 `(agent, owner)` 对应一份 Markdown 记忆文件与一份 journal。
 * 记忆是「整理后的结论」而非会话原文，重写时整体原子替换。</p>
 */
export class MemoryStore {
  private readonly root: string;

  constructor(memoryDir: string) {
    this.root = memoryDir;
    mkdirSync(memoryDir, { recursive: true });
  }

  /** 记忆文件路径。 */
  pathOf(agent: string, owner: string): string {
    return join(this.root, safeName(agent), `${safeName(owner)}.md`);
  }

  /** journal 路径。 */
  journalOf(agent: string, owner: string): string {
    return join(this.root, safeName(agent), `${safeName(owner)}.journal.jsonl`);
  }

  /** 读取记忆正文；不存在时返回空字符串。 */
  read(agent: string, owner: string): string {
    const file = this.pathOf(agent, owner);
    if (!existsSync(file)) {
      return "";
    }
    return readFileSync(file, "utf8");
  }

  /** 读取记忆视图。 */
  view(agent: string, owner: string): MemoryView {
    const content = this.read(agent, owner);
    const cursor = this.cursor(agent, owner);
    return {
      agent,
      owner,
      content,
      ...(cursor.lastConsolidatedAt ? { updatedAt: cursor.lastConsolidatedAt } : {}),
      ...(cursor.summarizedUntil ? { summarizedUntil: cursor.summarizedUntil } : {}),
    };
  }

  /**
   * 原子写入记忆正文。
   *
   * @param content 已整理好的 Markdown
   * @param maxBytes 允许的最大字节数；超限抛 `memory_overflow`
   */
  write(agent: string, owner: string, content: string, maxBytes: number): void {
    const bytes = Buffer.byteLength(content);
    if (bytes > maxBytes) {
      throw new Error("memory_overflow");
    }
    const file = this.pathOf(agent, owner);
    mkdirSync(join(this.root, safeName(agent)), { recursive: true });
    const tmp = `${file}.tmp-${process.pid}`;
    writeFileSync(tmp, content, { mode: 0o600 });
    renameSync(tmp, file);
  }

  /** 清空记忆（记忆正文与 journal 一并删除）。 */
  clear(agent: string, owner: string): boolean {
    let removed = false;
    for (const file of [this.pathOf(agent, owner), this.journalOf(agent, owner)]) {
      if (existsSync(file)) {
        rmSync(file, { force: true });
        removed = true;
      }
    }
    return removed;
  }

  /** 追加 journal 记录。 */
  append(entry: MemoryJournalEntry): void {
    const file = this.journalOf(entry.agent, entry.owner);
    mkdirSync(join(this.root, safeName(entry.agent)), { recursive: true });
    appendFileSync(file, `${JSON.stringify(entry)}\n`, { mode: 0o600 });
  }

  /**
   * 读取游标。
   *
   * <p>游标由 journal 的 `ok` 记录推导，不单独落文件；
   * 因此 journal 被删除时游标一并重置，属于可接受的重建语义。</p>
   */
  cursor(agent: string, owner: string): MemoryCursor {
    const cursor: MemoryCursor = { lastTurnCount: 0, aboveThreshold: false };
    const file = this.journalOf(agent, owner);
    if (!existsSync(file)) {
      return cursor;
    }
    for (const line of readFileSync(file, "utf8").split("\n")) {
      if (!line.trim()) {
        continue;
      }
      let entry: any;
      try {
        entry = JSON.parse(line);
      } catch {
        continue;
      }
      if (entry.result !== "ok") {
        continue;
      }
      if (entry.sessionsSummarizedUntil) {
        cursor.summarizedUntil = entry.sessionsSummarizedUntil;
      }
      cursor.lastConsolidatedAt = entry.ts ?? cursor.lastConsolidatedAt;
    }
    return cursor;
  }

  /** 记忆根目录。 */
  dir(): string {
    return this.root;
  }
}

/** 把 `agent` / `owner` 清洗为可安全用于文件名的片段。 */
function safeName(value: string): string {
  const cleaned = String(value).replace(/[^A-Za-z0-9._-]/g, "_");
  return cleaned.length > 0 ? cleaned : "_";
}
