import { readdir, readFile } from "node:fs/promises";
import { homedir } from "node:os";
import path from "node:path";
import type { SessionKind, SlashCommand } from "../protocol/index.js";
import { isRecord } from "../util/is-record.js";

/** Claude Code's own commands, for suggestions; the agent itself decides what runs. */
const CLAUDE_BUILT_INS: SlashCommand[] = [
  { name: "add-dir", description: "Add a working folder" },
  { name: "agents", description: "Manage sub-agents" },
  { name: "clear", description: "Clear the conversation" },
  { name: "compact", description: "Summarise the conversation to free context" },
  { name: "config", description: "Open settings" },
  { name: "context", description: "Show what fills the context" },
  { name: "cost", description: "Show the session's cost" },
  { name: "doctor", description: "Check the installation" },
  { name: "exit", description: "Quit Claude" },
  { name: "export", description: "Export the conversation" },
  { name: "help", description: "List commands" },
  { name: "hooks", description: "Manage hooks" },
  { name: "init", description: "Write a CLAUDE.md for this project" },
  { name: "mcp", description: "Manage MCP servers" },
  { name: "memory", description: "Edit memory files" },
  { name: "model", description: "Change the model" },
  { name: "permissions", description: "Manage permissions" },
  { name: "plugin", description: "Manage plugins" },
  { name: "rename", description: "Rename the conversation" },
  { name: "resume", description: "Resume a conversation" },
  { name: "review", description: "Review a pull request" },
  { name: "rewind", description: "Go back to an earlier point" },
  { name: "status", description: "Show status" },
  { name: "usage", description: "Show plan usage" },
];

/** Codex's own commands. */
const CODEX_BUILT_INS: SlashCommand[] = [
  { name: "approvals", description: "Change what needs approval" },
  { name: "compact", description: "Summarise the conversation to free context" },
  { name: "diff", description: "Show the git diff" },
  { name: "init", description: "Write an AGENTS.md for this project" },
  { name: "mcp", description: "List MCP tools" },
  { name: "mention", description: "Mention a file" },
  { name: "model", description: "Change the model" },
  { name: "new", description: "Start a new conversation" },
  { name: "quit", description: "Quit Codex" },
  { name: "review", description: "Review the changes" },
  { name: "status", description: "Show status" },
];

/** The longest description sent. */
const MAX_DESCRIPTION = 120;

export interface CommandDirs {
  /** Claude's config folder: `CLAUDE_CONFIG_DIR`, else `~/.claude`. */
  claudeDir: string;
  /** Codex's home: `CODEX_HOME`, else `~/.codex`. */
  codexDir: string;
}

export function commandDirs(env: NodeJS.ProcessEnv = process.env): CommandDirs {
  return {
    claudeDir: env.CLAUDE_CONFIG_DIR ?? path.join(homedir(), ".claude"),
    codexDir: env.CODEX_HOME ?? path.join(homedir(), ".codex"),
  };
}

/**
 * The slash commands an agent started in [cwd] offers, without the slash, sorted by name: its
 * built-ins, then for Claude the user's and the project's commands and skills and those of the
 * plugins enabled for it, and for Codex the user's prompts. A file that cannot be read is skipped.
 */
export async function listCommands(
  kind: SessionKind,
  cwd: string,
  dirs: CommandDirs = commandDirs(),
): Promise<SlashCommand[]> {
  let found: SlashCommand[];
  if (kind === "claude") found = [...CLAUDE_BUILT_INS, ...(await claudeCommands(cwd, dirs))];
  else if (kind === "codex") found = [...CODEX_BUILT_INS, ...(await codexPrompts(dirs.codexDir))];
  else return [];
  const byName = new Map<string, SlashCommand>();
  for (const command of found) if (!byName.has(command.name)) byName.set(command.name, command);
  return [...byName.values()].sort((a, b) => a.name.localeCompare(b.name));
}

async function claudeCommands(cwd: string, dirs: CommandDirs): Promise<SlashCommand[]> {
  const project = path.join(cwd, ".claude");
  const plugins = await enabledPlugins(cwd, dirs.claudeDir);
  const lists = await Promise.all([
    commandsIn(path.join(project, "commands")),
    skillsIn(path.join(project, "skills")),
    commandsIn(path.join(dirs.claudeDir, "commands")),
    skillsIn(path.join(dirs.claudeDir, "skills")),
    ...plugins.map(async ({ name, dir }) => {
      const own = [
        ...(await commandsIn(path.join(dir, "commands"))),
        ...(await skillsIn(path.join(dir, "skills"))),
      ];
      return own.map((c) => ({ ...c, name: `${name}:${c.name}` }));
    }),
  ]);
  return lists.flat();
}

/** `*.md` under [dir], named by their path with `:` between folders: `frontend:test`. */
async function commandsIn(dir: string, prefix = ""): Promise<SlashCommand[]> {
  const entries = await readdir(dir, { withFileTypes: true }).catch(() => []);
  const lists = await Promise.all(
    entries.map(async (entry): Promise<SlashCommand[]> => {
      if (entry.name.startsWith(".")) return [];
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) return commandsIn(full, `${prefix}${entry.name}:`);
      if (!entry.isFile() || !entry.name.endsWith(".md")) return [];
      const text = await readFile(full, "utf8").catch(() => undefined);
      if (text === undefined) return [];
      const name = prefix + entry.name.slice(0, -".md".length);
      return [withDescription(name, describe(text))];
    }),
  );
  return lists.flat();
}

/** Each `<skill>/SKILL.md` under [dir], named by its front matter's `name`, else its folder. */
async function skillsIn(dir: string): Promise<SlashCommand[]> {
  const entries = await readdir(dir, { withFileTypes: true }).catch(() => []);
  const lists = await Promise.all(
    entries.map(async (entry): Promise<SlashCommand[]> => {
      if (!entry.isDirectory() || entry.name.startsWith(".")) return [];
      const text = await readFile(path.join(dir, entry.name, "SKILL.md"), "utf8").catch(
        () => undefined,
      );
      if (text === undefined) return [];
      const name = frontMatter(text).name ?? entry.name;
      return [withDescription(name, describe(text))];
    }),
  );
  return lists.flat();
}

async function codexPrompts(codexDir: string): Promise<SlashCommand[]> {
  const prompts = await commandsIn(path.join(codexDir, "prompts"));
  return prompts
    .filter((p) => !p.name.includes(":"))
    .map((p) => ({ ...p, name: `prompts:${p.name}` }));
}

interface PluginDir {
  name: string;
  dir: string;
}

/**
 * Plugins installed for every project or for [cwd], less those a settings file turns off
 * (`enabledPlugins`: user settings, then the project's, then its local ones).
 */
async function enabledPlugins(cwd: string, claudeDir: string): Promise<PluginDir[]> {
  const installed = await readJson(path.join(claudeDir, "plugins", "installed_plugins.json"));
  const plugins = isRecord(installed) && isRecord(installed.plugins) ? installed.plugins : {};
  const enabled: Record<string, unknown> = {};
  for (const file of [
    path.join(claudeDir, "settings.json"),
    path.join(cwd, ".claude", "settings.json"),
    path.join(cwd, ".claude", "settings.local.json"),
  ]) {
    const settings = await readJson(file);
    if (isRecord(settings) && isRecord(settings.enabledPlugins)) {
      Object.assign(enabled, settings.enabledPlugins);
    }
  }
  const found: PluginDir[] = [];
  for (const [key, installs] of Object.entries(plugins)) {
    if (enabled[key] === false || !Array.isArray(installs)) continue;
    const install = installs.find(
      (i): i is Record<string, unknown> =>
        isRecord(i) &&
        typeof i.installPath === "string" &&
        (i.scope === "user" || (typeof i.projectPath === "string" && samePath(i.projectPath, cwd))),
    );
    if (install === undefined) continue;
    const dir = install.installPath as string;
    // Claude names a plugin's commands after its manifest, which can differ from its key.
    const manifest = await readJson(path.join(dir, ".claude-plugin", "plugin.json"));
    const name =
      isRecord(manifest) && typeof manifest.name === "string" && manifest.name !== ""
        ? manifest.name
        : (key.split("@")[0] ?? key);
    found.push({ name, dir });
  }
  return found;
}

function samePath(a: string, b: string): boolean {
  const norm = (p: string) =>
    path.win32
      .resolve(p)
      .replace(/[\\/]+$/, "")
      .toLowerCase();
  return norm(a) === norm(b);
}

async function readJson(file: string): Promise<unknown> {
  try {
    return JSON.parse(await readFile(file, "utf8")) as unknown;
  } catch {
    return undefined;
  }
}

function withDescription(name: string, description: string | undefined): SlashCommand {
  return description === undefined ? { name } : { name, description };
}

/** The front matter's `description`, else the first line of text, cut to [MAX_DESCRIPTION]. */
function describe(text: string): string | undefined {
  const fm = frontMatter(text);
  const line =
    fm.description ??
    fm.body
      .split(/\r?\n/)
      .map((l) => l.replace(/^#+\s*/, "").trim())
      .find((l) => l !== "");
  if (line === undefined) return undefined;
  return line.length > MAX_DESCRIPTION ? `${line.slice(0, MAX_DESCRIPTION - 1)}…` : line;
}

/** The `name` and `description` of a `---` front matter block, and the text after it. */
export function frontMatter(text: string): { name?: string; description?: string; body: string } {
  const match = /^---\r?\n([\s\S]*?)\r?\n---\r?\n?/.exec(text);
  if (match === null) return { body: text };
  const out: { name?: string; description?: string; body: string } = {
    body: text.slice(match[0].length),
  };
  const lines = (match[1] ?? "").split(/\r?\n/);
  lines.forEach((line, i) => {
    const field = /^(name|description):\s*(.*)$/.exec(line);
    if (field === null) return;
    let value = (field[2] ?? "").trim();
    // A folded or literal block (`>`, `|-`…): its indented lines that follow, joined.
    if (/^[>|][+-]?$/.test(value)) {
      const block: string[] = [];
      for (const next of lines.slice(i + 1)) {
        if (!/^\s/.test(next) && next.trim() !== "") break;
        block.push(next.trim());
      }
      value = block.filter((l) => l !== "").join(" ");
    }
    value = value.replace(/^(["'])(.*)\1$/, "$2");
    if (value !== "") out[field[1] as "name" | "description"] = value;
  });
  return out;
}
