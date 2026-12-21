import { isRecord } from "../../../util/is-record.js";
import type { AgentSignal } from "../../sessions/state.js";
import { permissionSummary } from "../claude/hooks.js";
import { truncate } from "../summarize.js";

/** Longest command shown on a permission card, the ellipsis included. */
const SUMMARY_MAX = 2000;

export interface CodexNotifyResult {
  signals: AgentSignal[];
  meta?: { agentSessionId?: string };
}

/**
 * Maps the JSON payload Codex passes to its `notify` program. Only `agent-turn-complete` means
 * something to us (a `turn_end`); anything else, or anything malformed, yields no signals.
 */
export function mapCodexNotify(payload: unknown): CodexNotifyResult {
  if (!isRecord(payload) || payload.type !== "agent-turn-complete") return { signals: [] };
  const last = payload["last-assistant-message"];
  const signal: AgentSignal =
    typeof last === "string" ? { kind: "turn_end", lastMessage: last } : { kind: "turn_end" };
  const threadId = payload["thread-id"];
  return typeof threadId === "string"
    ? { signals: [signal], meta: { agentSessionId: threadId } }
    : { signals: [signal] };
}

let permissionCounter = 0;

/**
 * Codex's PermissionRequest hook, sent as its approval prompt opens (Codex writes nothing to the
 * rollout then): a permission card with the command and Codex's reason for asking. Codex names
 * its shell tool `Bash`, as Claude does, so the summary reads the same fields.
 */
export function mapCodexPermission(payload: unknown): AgentSignal[] {
  if (!isRecord(payload)) return [];
  const tool = typeof payload.tool_name === "string" ? payload.tool_name : "";
  if (tool === "") return [];
  const input = isRecord(payload.tool_input) ? payload.tool_input : {};
  const command = Array.isArray(input.command) ? input.command.join(" ") : input.command;
  const summary =
    typeof command === "string" && command.trim() !== ""
      ? truncate(command, SUMMARY_MAX)
      : permissionSummary(tool, input);
  const detail = typeof input.description === "string" ? input.description.trim() : "";
  permissionCounter += 1;
  return [
    {
      kind: "pending",
      pending: {
        kind: "permission",
        id: `codex-perm-${permissionCounter}`,
        tool,
        summary,
        ...(detail !== "" && { detail }),
      },
    },
  ];
}
