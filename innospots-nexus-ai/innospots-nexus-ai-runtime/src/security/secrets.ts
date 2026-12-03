import { readFileSync, existsSync } from "node:fs";
import { join } from "node:path";

export interface Secrets {
  get(name: string): string | undefined;
}

/**
 * 基于 dotenv 文件与受控环境变量的密钥来源。
 *
 * <p>支持按顺序查找多个 `secrets.env`，先命中者生效。多租户部署下典型顺序是
 * 「租户目录优先，根目录兜底」，使租户可覆盖个别密钥而不影响其他租户。</p>
 */
export class EnvSecrets implements Secrets {
  private readonly values: Record<string, string>;

  /**
   * @param dataDir 主数据目录；其下 `secrets.env` 会被读取
   * @param env 环境变量来源
   * @param fallbackDirs 兜底目录，按顺序在主目录之后查找 `secrets.env`
   */
  constructor(dataDir: string, env: NodeJS.ProcessEnv = process.env, fallbackDirs: string[] = []) {
    const values: Record<string, string> = {};
    for (const dir of [dataDir, ...fallbackDirs]) {
      const file = join(dir, "secrets.env");
      if (!existsSync(file)) continue;
      for (const line of readFileSync(file, "utf8").split(/\r?\n/)) {
        const match = /^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)\s*$/.exec(line);
        if (!match) continue;
        const key = match[1];
        // 先命中者优先：租户文件已定义的键不被根目录或环境变量覆盖。
        if (key in values) continue;
        values[key] = match[2].replace(/^['"]|['"]$/g, "");
      }
    }
    for (const [key, value] of Object.entries(env)) {
      if (key.startsWith("NEXUS_AI_") && value != null && !(key in values)) {
        values[key] = value;
      }
    }
    this.values = values;
  }

  get(name: string): string | undefined {
    return this.values[name];
  }
}

export function interpolate(value: string, secrets: Secrets): string {
  return value.replace(/\$\{([A-Za-z_][A-Za-z0-9_]*)\}/g, (_, name: string) => {
    const secret = secrets.get(name);
    if (secret == null) throw new Error(`missing secret ${name}`);
    return secret;
  });
}

export function sanitizeEnv(base: NodeJS.ProcessEnv, dataDir: string): NodeJS.ProcessEnv {
  const allowed = ["PATH", "LANG", "LC_ALL", "TZ", "NEXUS_AI_LOG_LEVEL", "NEXUS_AI_MASTER_KEY", "NEXUS_AI_CONFIG_URL"];
  const env: NodeJS.ProcessEnv = { NODE_ENV: "production", NEXUS_AI_HOME: dataDir };
  for (const key of allowed) {
    if (base[key] != null) env[key] = base[key];
  }
  return env;
}
