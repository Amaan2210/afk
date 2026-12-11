export interface ClaudeHookTarget {
  nodeExe: string;
  cliEntry: string;
  /** The session's folder for files sent from the phone, which Claude may read without asking. */
  uploadsDir?: string;
}

export const CLAUDE_HOOK_EVENTS = [
  "SessionStart",
  "UserPromptSubmit",
  "PreToolUse",
  "PostToolUse",
  "Notification",
  "PermissionRequest",
  "Stop",
  "SubagentStart",
  "SubagentStop",
  "SessionEnd",
] as const;

export type ClaudeHookEvent = (typeof CLAUDE_HOOK_EVENTS)[number];

interface CommandHook {
  type: "command";
  command: string;
  timeout: number;
}

interface HookMatcher {
  matcher?: string;
  hooks: CommandHook[];
}

export interface ClaudeSettings {
  hooks: Record<ClaudeHookEvent, HookMatcher[]>;
  permissions?: { additionalDirectories: string[] };
  statusLine: { type: "command"; command: string; padding: number; refreshInterval: number };
}

/** Tool hooks only need the question tool; every other tool call stays unhooked. */
const MATCHERS: Partial<Record<ClaudeHookEvent, string>> = {
  PreToolUse: "AskUserQuestion",
  PostToolUse: "AskUserQuestion",
};

/** Seconds. The relay itself gives up on the daemon well inside this. */
const HOOK_TIMEOUT = 10;

/**
 * Seconds between two runs of the status line besides Claude Code's own (a new message, a mode
 * change). The relay hides the user's status line while a phone shows the terminal; without a
 * timer, a line drawn while no phone looked stayed on the phone until the next message.
 */
const STATUSLINE_REFRESH = 3;

/** Absolute node + absolute script, both quoted, so neither PATH nor spaces matter. */
function relayCommand(t: ClaudeHookTarget, ...args: string[]): string {
  return [`"${t.nodeExe}"`, `"${t.cliEntry}"`, ...args].join(" ");
}

/**
 * The settings passed to Claude Code with `--settings` for one session: every hook event and
 * the status line relay to `afk`, and the uploads folder may be read. The user's own settings file
 * is never read or written here.
 */
export function renderClaudeSettings(t: ClaudeHookTarget): ClaudeSettings {
  const hooks = {} as Record<ClaudeHookEvent, HookMatcher[]>;
  for (const event of CLAUDE_HOOK_EVENTS) {
    const matcher = MATCHERS[event];
    const hook: CommandHook = {
      type: "command",
      command: relayCommand(t, "hook", event),
      timeout: HOOK_TIMEOUT,
    };
    hooks[event] = [matcher ? { matcher, hooks: [hook] } : { hooks: [hook] }];
  }
  return {
    hooks,
    ...(t.uploadsDir !== undefined && { permissions: { additionalDirectories: [t.uploadsDir] } }),
    statusLine: {
      type: "command",
      command: relayCommand(t, "statusline"),
      padding: 0,
      refreshInterval: STATUSLINE_REFRESH,
    },
  };
}
