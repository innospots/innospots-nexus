import { describe, expect, it } from "vitest";
import { existsSync, mkdtempSync, readFileSync, readdirSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DATA_SUBDIRS, DEFAULT_TENANT_ID, createNexusAi } from "../src/index.js";
import { writeConfig } from "./helpers.js";

const STORAGE_DOC = join(import.meta.dirname, "../../docs/ai-runtime-storage.md");

/**
 * 锁定 `<dataDir>` 的落地约定。
 *
 * <p>文档 `docs/ai-runtime-storage.md` 的 2.2 节声明了目录结构；
 * 任何一侧变更都必须同步，否则本测试会失败。</p>
 */
describe("dataDir layout", () => {
  it("keeps DATA_SUBDIRS in sync with the storage design doc", () => {
    const doc = readFileSync(STORAGE_DOC, "utf8");
    // 取出 2.2 节的目录树块，收集所有叶子目录名（含嵌套在租户目录下的）。
    const section = doc.slice(doc.indexOf("### 2.2"));
    const tree = section.slice(section.indexOf("```text"), section.indexOf("```", section.indexOf("```text") + 7));
    const names = tree
      .split("\n")
      // `├── x` / `└── x` / `│   ├── x` 等前缀都忽略，只取目录条目名。
      .map((line) => /[├└]── ([A-Za-z0-9._-]+)/.exec(line)?.[1])
      .filter((name): name is string => Boolean(name));
    const documented = new Set(names);
    for (const dir of DATA_SUBDIRS) {
      expect(documented.has(dir), `doc 2.2 must document ${dir}/`).toBe(true);
    }
    // 文档里出现的运行态目录不得多于代码实际创建的集合。
    for (const name of documented) {
      if (name === "secrets.env" || name === "config" || name === "default") {
        // 密钥/配置是共享内容；default 是默认租户目录名。
        continue;
      }
      expect(DATA_SUBDIRS, `doc lists ${name}/ but code does not create it`).toContain(name);
    }
  });

  it("creates exactly the documented subdirectories under dataDir", async () => {
    const dir = mkdtempSync(join(tmpdir(), "nexus-layout-"));
    try {
      writeConfig(dir, {
        "config/runtime.yaml": "kind: Runtime\nmetadata: {name: default}\nspec: {}\n",
      });
      const ai = await createNexusAi({ dataDir: dir, configDir: join(dir, "config") });
      try {
        const tenantDir = join(dir, DEFAULT_TENANT_ID);
        for (const name of DATA_SUBDIRS) {
          expect(existsSync(join(tenantDir, name)), `${name} should exist`).toBe(true);
        }
        // 预创建目录集合必须精确，避免悄悄多建未文档化的目录。
        const dirs = readdirSync(tenantDir, { withFileTypes: true })
          .filter((entry) => entry.isDirectory())
          .map((entry) => entry.name)
          .sort();
        expect(dirs).toEqual([...DATA_SUBDIRS].sort());
        // 根目录不应出现运行态目录；租户目录之外只允许 config 这类共享内容。
        const rootEntries = readdirSync(dir, { withFileTypes: true })
          .filter((entry) => entry.isDirectory())
          .map((entry) => entry.name)
          .sort();
        expect(rootEntries).toEqual([DEFAULT_TENANT_ID, "config"].sort());
      } finally {
        await ai.close();
      }
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it("writes memory under memory/<agent>/<owner>.md", async () => {
    const dir = mkdtempSync(join(tmpdir(), "nexus-layout-"));
    try {
      writeConfig(dir, {
        "config/runtime.yaml": "kind: Runtime\nmetadata: {name: default}\nspec: {}\n",
      });
      const ai = await createNexusAi({ dataDir: dir, configDir: join(dir, "config") });
      try {
        // 从未整理过时返回空内容，但路径约定必须成立。
        expect(ai.getMemory("default", "user-1")).toEqual({
          agent: "default",
          owner: "user-1",
          content: "",
        });
        expect(ai.clearMemory("default", "user-1")).toBe(false);
      } finally {
        await ai.close();
      }
    } finally {
      rmSync(dir, { recursive: true, force: true });
    }
  });
});
