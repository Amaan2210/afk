import type { Pending } from "../../../protocol/index.js";
import { isRecord } from "../../../util/is-record.js";
import type { ClaudeHookEvent } from "../../../launch/claude-settings.js";
import type { AgentSignal } from "../../sessions/state.js";
import { questionFromAskUserInput } from "./question.js";

export type { ClaudeHookEvent };

export interface HookMapping {
  signals: AgentSignal[];
  meta?: { agentSessionId?: string; transcriptPath?: string; cwd?: string };
}

const QUESTION_TOOL = "AskUserQuestion";
const USED_TOOL = /use (\S+)/i;

/** Permission ids are unique within one daemon run. */
let permissionCounter = 0;

/**
 * Maps one Claude Code hook payload to the signals (and, for SessionStart, the session meta) it
 * implies. An unknown event, an event with no signal, or a malformed payload maps to no
 * signals; this never throws.
 */
export function mapClaudeHook(event: string, payload: unknown): HookMapping {
  if (!isRecord(payload)) return { signals: [] };
  switch (event as ClaudeHookEvent) {
    case "SessionStart":
      return { signals: [], meta: sessionMeta(payload) };
    case "UserPromptSubmit":
      return { signals: [{ kind: "turn_start" }] };
    case "PreToolUse":
      return { signals: preToolUse(payload) };
    case "PostToolUse":
      return { signals: postToolUse(payload) };
    case "Notification":
      return { signals: notification(payload) };
    case "PermissionRequest":
      return { signals: permissionRequest(payload) };
    // Claude fires Stop before its transcript always has the reply, so the reply comes from the
    // hook itself; without one the hub falls back to the transcript.
    case "Stop": {
      const last = payload.last_assistant_message;
      return {
        signals: [
          typeof last === "string" && last.trim() !== ""
            ? { kind: "turn_end", lastMessage: last }
            : { kind: "turn_end" },
        ],
      };
    }
    case "SubagentStart":
      return { signals: [{ kind: "subagent_start" }] };
    case "SubagentStop":
      return { signals: [{ kind: "subagent_stop" }] };
    default:
      return { signals: [] };
  }
}

/** The pending question of an AskUserQuestion tool input, if well formed. */
export function pendingFromAskUserQuestion(
  toolUseId: string,
  toolInput: unknown,
): Pending | undefined {
  return questionFromAskUserInput(toolUseId, toolInput);
}

function sessionMeta(payload: Record<string, unknown>): NonNullable<HookMapping["meta"]> {
  return {
    ...(typeof payload.session_id === "string" && { agentSessionId: payload.session_id }),
    ...(typeof payload.transcript_path === "string" && {
      transcriptPath: payload.transcript_path,
    }),
    ...(typeof payload.cwd === "string" && { cwd: payload.cwd }),
  };
}

function preToolUse(payload: Record<string, unknown>): AgentSignal[] {
  if (payload.tool_name !== QUESTION_TOOL || typeof payload.tool_use_id !== "string") return [];
  const pending = pendingFromAskUserQuestion(payload.tool_use_id, payload.tool_input);
  return pending === undefined ? [] : [{ kind: "pending", pending }];
}

function postToolUse(payload: Record<string, unknown>): AgentSignal[] {
  if (payload.tool_name !== QUESTION_TOOL || typeof payload.tool_use_id !== "string") return [];
  return [{ kind: "pending_cleared", pendingId: payload.tool_use_id }];
}

/** Input fields that say what a tool call is about, by tool; others show their first text. */
const SUMMARY_FIELDS: Record<string, string[]> = {
  Bash: ["command"],
  PowerShell: ["command"],
  Read: ["file_path"],
  Edit: ["file_path"],
  MultiEdit: ["file_path"],
  Write: ["file_path"],
  NotebookEdit: ["notebook_path"],
  WebFetch: ["url"],
  WebSearch: ["query"],
  Glob: ["pattern"],
  Grep: ["pattern"],
};

/** The longest summary sent; a longer command is cut, and the terminal still shows it whole. */
const SUMMARY_MAX = 2000;

/** What a permission prompt for [tool] with [input] is about: a command, a path, a URL. */
export function permissionSummary(tool: string, input: unknown): string {
  if (!isRecord(input)) return "";
  const named = (SUMMARY_FIELDS[tool] ?? []).map((k) => input[k]);
  const text = [...named, ...Object.values(input)].find(
    (v): v is string => typeof v === "string" && v.trim() !== "",
  );
  if (text === undefined) return "";
  return text.length > SUMMARY_MAX ? `${text.slice(0, SUMMARY_MAX)}…` : text;
}

/**
 * Claude is about to ask to use a tool: the prompt, with the tool and what it would run. This
 * arrives as the dialog opens, with details; the Notification below comes later, without them.
 */
function permissionRequest(payload: Record<string, unknown>): AgentSignal[] {
  const tool = typeof payload.tool_name === "string" ? payload.tool_name : "";
  if (tool === "" || tool === QUESTION_TOOL) return [];
  permissionCounter += 1;
  return [
    {
      kind: "pending",
      pending: {
        kind: "permission",
        id: `perm-${permissionCounter}`,
        tool,
        summary: permissionSummary(tool, payload.tool_input),
      },
    },
  ];
}

function notification(payload: Record<string, unknown>): AgentSignal[] {
  if (payload.notification_type !== "permission_prompt") return [];
  const message = typeof payload.message === "string" ? payload.message : "";
  const tool = USED_TOOL.exec(message)?.[1]?.replace(/[.,;:!?]+$/, "") || "unknown";
  // Claude Code reports its question dialog as a permission prompt for the question tool. The
  // question itself is already pending (PreToolUse), with its options; this adds nothing to answer.
  if (tool === QUESTION_TOOL) return [];
  permissionCounter += 1;
  return [
    {
      kind: "pending",
      pending: { kind: "permission", id: `perm-${permissionCounter}`, tool, summary: message },
      fallback: true,
    },
  ];
}
