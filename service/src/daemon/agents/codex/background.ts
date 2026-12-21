import type { BackgroundTask } from "../../../protocol/index.js";
import { isRecord } from "../../../util/is-record.js";
import { truncate } from "../summarize.js";
import { joinText } from "./rollout-parts.js";

const MAX_LABEL = 80;
/** One result chunk of a command, as Codex prints it in a tool's output: a flat JSON object. */
const CHUNK = /\{[^{}]*"session_id"\s*:\s*\d+[^{}]*\}/g;
/** The first command a code-mode cell starts: `exec_command({cmd:"..."`. */
const EXEC_CMD = /exec_command\(\{\s*"?cmd"?\s*:\s*"((?:[^"\\]|\\.)*)"/g;

/**
 * The commands a Codex session leaves running, read from its rollout. A command still running when
 * its tool returns shows in the output as a result chunk with a `session_id` and no `exit_code`;
 * it has ended once a chunk for that session has an exit code, or Codex reports the command
 * (`item_completed`, `CommandExecution`) with that process id. A command started before `since`
 * (an older run of a resumed conversation) is not this session's.
 */
export class CodexShells {
  private readonly sinceMs: number;

  constructor(since?: string) {
    const ms = since === undefined ? Number.NaN : Date.parse(since);
    this.sinceMs = Number.isNaN(ms) ? Number.NEGATIVE_INFINITY : ms;
  }

  private readonly running = new Map<string, BackgroundTask>();
  /** What each tool call ran, in order, by call id, until its output is read. */
  private readonly labels = new Map<string, string[]>();

  get tasks(): BackgroundTask[] {
    return [...this.running.values()];
  }

  /** Reads one rollout line; true when the list of running commands changed. */
  push(line: unknown): boolean {
    if (!isRecord(line) || !isRecord(line.payload)) return false;
    const p = line.payload;
    const at = typeof line.timestamp === "string" ? line.timestamp : new Date().toISOString();
    if (line.type === "event_msg") {
      if (p.type !== "item_completed" || !isRecord(p.item)) return false;
      const item = p.item;
      if (item.type !== "CommandExecution" || typeof item.process_id !== "string") return false;
      return this.running.delete(item.process_id);
    }
    if (line.type !== "response_item" || typeof p.call_id !== "string") return false;
    if (p.type === "custom_tool_call" || p.type === "function_call") {
      const labels = labelsOf(p.type === "custom_tool_call" ? p.input : p.arguments);
      if (labels.length > 0) this.labels.set(p.call_id, labels);
      return false;
    }
    if (p.type !== "custom_tool_call_output" && p.type !== "function_call_output") return false;
    const labels = this.labels.get(p.call_id) ?? [];
    this.labels.delete(p.call_id);
    return this.chunks(textOf(p.output), labels, at);
  }

  /** A cell's chunks come in the order it started its commands; a poll of an old one has no label. */
  private chunks(text: string, labels: string[], at: string): boolean {
    let changed = false;
    let index = 0;
    for (const match of text.matchAll(CHUNK)) {
      const label = labels[index++];
      const chunk = parseJson(match[0].replace(/\\"/g, '"'));
      if (!isRecord(chunk) || typeof chunk.session_id !== "number") continue;
      const id = String(chunk.session_id);
      if (typeof chunk.exit_code === "number") {
        changed = this.running.delete(id) || changed;
      } else if (!this.running.has(id) && !(Date.parse(at) < this.sinceMs)) {
        const name = label ?? `Command ${id}`;
        this.running.set(id, { id, kind: "shell", label: name, startedAt: at });
        changed = true;
      }
    }
    return changed;
  }
}

/** The commands a tool call runs: a code-mode cell's `exec_command`s, else its `cmd`/`command`. */
function labelsOf(input: unknown): string[] {
  if (typeof input !== "string") return [];
  const fromCell = [...input.matchAll(EXEC_CMD)].map((m) =>
    truncate(unescape(m[1] ?? ""), MAX_LABEL),
  );
  if (fromCell.length > 0) return fromCell;
  const args = parseJson(input);
  if (!isRecord(args)) return [];
  const cmd = args.cmd ?? args.command;
  if (typeof cmd === "string") return [truncate(cmd, MAX_LABEL)];
  if (Array.isArray(cmd) && cmd.every((c) => typeof c === "string")) {
    return [truncate(cmd.join(" "), MAX_LABEL)];
  }
  return [];
}

function textOf(output: unknown): string {
  if (typeof output === "string") return output;
  if (Array.isArray(output)) return joinText(output) ?? "";
  return isRecord(output) && typeof output.content === "string" ? output.content : "";
}

function unescape(text: string): string {
  const parsed = parseJson(`"${text}"`);
  return typeof parsed === "string" ? parsed : text;
}

function parseJson(text: string): unknown {
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return undefined;
  }
}
