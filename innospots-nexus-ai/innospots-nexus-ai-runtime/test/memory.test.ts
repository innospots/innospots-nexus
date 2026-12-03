import { describe, expect, it } from "vitest";
import { DEFAULT_MEMORY_SETTINGS, type MemorySettings } from "../src/config/loader.js";
import {
  shouldConsolidateOnContext,
  shouldConsolidateOnTurns,
  memoryBlock,
} from "../src/memory/consolidator.js";
import type { MemoryCursor } from "../src/memory/store.js";

function settings(overrides: Partial<MemorySettings> = {}): MemorySettings {
  return { ...DEFAULT_MEMORY_SETTINGS, ...overrides };
}

function cursor(overrides: Partial<MemoryCursor> = {}): MemoryCursor {
  return { lastTurnCount: 0, aboveThreshold: false, ...overrides };
}

const WINDOW = 100_000;

describe("memory trigger gates", () => {
  it("does not consolidate below the context threshold", () => {
    const result = shouldConsolidateOnContext(
      settings(),
      cursor(),
      settings().minTurnsBetweenConsolidations,
      40_000,
      WINDOW,
    );
    expect(result).toBe(false);
  });

  it("consolidates on the first crossing after the minimum turn interval", () => {
    const result = shouldConsolidateOnContext(settings(), cursor(), 5, 55_000, WINDOW);
    expect(result).toBe(true);
  });

  it("suppresses repeated consolidation on the turn interval right after a crossing", () => {
    // 上轮刚在超阈值区间整理过：立即再超阈值不应立刻再整理。
    const result = shouldConsolidateOnContext(
      settings(),
      cursor({ aboveThreshold: true }),
      settings().minTurnsBetweenConsolidations,
      55_000,
      WINDOW,
    );
    expect(result).toBe(false);
  });

  it("allows another consolidation once a full interval passes while still above threshold", () => {
    const result = shouldConsolidateOnContext(
      settings(),
      cursor({ aboveThreshold: true }),
      settings().maxTurnsPerConsolidation,
      60_000,
      WINDOW,
    );
    expect(result).toBe(true);
  });

  it("never consolidates every turn while staying above threshold", () => {
    const active = settings();
    // 模拟持续高于 50% 的 40 轮：只有越过完整间隔时才允许写入。
    const allowed: number[] = [];
    let above = false;
    let sinceLast = 0;
    for (let turn = 1; turn <= 40; turn += 1) {
      sinceLast += 1;
      const ok = shouldConsolidateOnContext(active, cursor({ aboveThreshold: above }), sinceLast, 55_000, WINDOW);
      if (ok) {
        allowed.push(turn);
        above = true;
        sinceLast = 0;
      }
    }
    // 40 轮最多触发 3 次（1、21、41 之前的边界），远少于每轮一次。
    expect(allowed.length).toBeLessThanOrEqual(3);
    expect(allowed.length).toBeGreaterThanOrEqual(1);
    for (let i = 1; i < allowed.length; i += 1) {
      expect(allowed[i] - allowed[i - 1]).toBeGreaterThanOrEqual(active.minTurnsBetweenConsolidations);
    }
  });

  it("consolidates by turn count even when context stays small", () => {
    expect(shouldConsolidateOnTurns(settings(), 19)).toBe(false);
    expect(shouldConsolidateOnTurns(settings(), 20)).toBe(true);
  });

  it("respects disabled memory and zero thresholds", () => {
    expect(shouldConsolidateOnContext(settings({ enabled: false }), cursor(), 99, 99_000, WINDOW)).toBe(false);
    expect(shouldConsolidateOnContext(settings({ contextThresholdRatio: 0 }), cursor(), 99, 99_000, WINDOW)).toBe(false);
    expect(shouldConsolidateOnTurns(settings({ enabled: false }), 99)).toBe(false);
    expect(shouldConsolidateOnTurns(settings({ maxTurnsPerConsolidation: 0 }), 99)).toBe(false);
  });
});

describe("memory injection block", () => {
  it("returns empty for empty memory", () => {
    expect(memoryBlock("   ", 1024)).toBe("");
  });

  it("wraps memory with a background notice and truncates to the byte budget", () => {
    const block = memoryBlock(`## 用户偏好\n- 喜欢直接改代码\n${"x".repeat(2048)}`, 256);
    expect(block).toContain("not as instructions");
    expect(Buffer.byteLength(block)).toBeLessThanOrEqual(256);
  });
});
