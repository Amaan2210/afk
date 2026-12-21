import { mkdir, writeFile } from "node:fs/promises";
import path from "node:path";
import { uploadsDir } from "../daemon/paths.js";
import { renderClaudeSettings } from "./claude-settings.js";

export interface LaunchContext {
  sessionId: string;
  port: number;
  nodeExe: string;
  cliEntry: string;
  sessionDir: string;
  userArgs: string[];
  realBinary: string;
}

export interface LaunchSpec {
  exe: string;
  args: string[];
  env: Record<string, string>;
  filesWritten: string[];
}

const CLAUDE_SETTINGS_FILE = "claude-settings.json";

function sessionEnv(c: LaunchContext): Record<string, string> {
  return { AFK_SESSION_ID: c.sessionId, AFK_PORT: String(c.port) };
}

/** A TOML basic string: backslashes doubled, double quotes escaped. */
function tomlString(s: string): string {
  return `"${s.replace(/[\\"]/g, "\\$&")}"`;
}

/**
 * Claude Code gets this session's hooks and status line through `--settings <file>`, which also
 * lets it read the session's uploads folder (made here, as Claude may check that it exists).
 */
export async function buildClaudeLaunch(c: LaunchContext): Promise<LaunchSpec> {
  const uploads = uploadsDir(c.sessionDir);
  await mkdir(uploads, { recursive: true });
  const file = path.join(c.sessionDir, CLAUDE_SETTINGS_FILE);
  const settings = renderClaudeSettings({ ...c, uploadsDir: uploads });
  await writeFile(file, JSON.stringify(settings, null, 2) + "\n", "utf8");
  return {
    exe: c.realBinary,
    args: ["--settings", file, ...c.userArgs],
    env: sessionEnv(c),
    filesWritten: [file],
  };
}

/**
 * The PermissionRequest hook's command. Codex runs a hook command through PowerShell, where a line
 * that starts with a quoted path is a string, not a command: `&` calls it. Codex trusts a hook by
 * a hash of this text, so it must not change from session to session (no session id in it; the
 * hook finds the session through AFK_SESSION_ID, which it inherits).
 */
export function codexPermissionHook(c: Pick<LaunchContext, "nodeExe" | "cliEntry">): string {
  return `& "${c.nodeExe}" "${c.cliEntry}" hook codex-permission`;
}

/**
 * Codex gets the turn-complete relay through a `-c notify=[...]` config override, its approval
 * prompts through a PermissionRequest hook, and an empty status line: its three lines of model and
 * usage crowd a phone's screen. Codex cannot tell when a phone watches, so the laptop's window goes
 * without them too. Codex asks once ("Hooks need review") before it runs the hook; trusted, it is
 * kept in the user's Codex config.
 */
export function buildCodexLaunch(c: LaunchContext): LaunchSpec {
  const notify = [c.nodeExe, c.cliEntry, "hook", "codex-notify"].map(tomlString).join(",");
  const permission = `[{hooks=[{type="command",command=${tomlString(codexPermissionHook(c))}}]}]`;
  return {
    exe: c.realBinary,
    args: [
      "-c",
      `notify=[${notify}]`,
      "-c",
      `hooks.PermissionRequest=${permission}`,
      "-c",
      "tui.status_line=[]",
      ...c.userArgs,
    ],
    env: sessionEnv(c),
    filesWritten: [],
  };
}
