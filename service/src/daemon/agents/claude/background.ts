import type { BackgroundTask } from "../../../protocol/index.js";
import { isRecord } from "../../../util/is-record.js";
import { truncate } from "../summarize.js";

const SHELL_TOOL = "Bash";
const AGENT_TOOL = "Agent";
/** Tools that stop a background task; Claude Code writes no notice for a task stopped this way. */
const STOP_TOOLS = new Set(["TaskStop", "KillShell"]);
/** Longest label carried for one task. */
const MAX_LABEL = 80;
/** Claude Code's notice that a background task ended, as a queued prompt or a user line. */
const TASK_ID = /<task-notification>[\s\S]*?<task-id>([^<\s]+)<\/task-id>/g;

type Block = Record<string, unknown>;

interface Started {
  kind: BackgroundTask["kind"];
  label: string;
}

/**
 * The shells and agents a Claude Code session runs in the background, read from its transcript.
 *
 * A Bash call (with `run_in_background`, or moved there when it timed out) or an Agent call is
 * running once its result names the task (`toolUseResult.backgroundTaskId`, or `agentId` with
 * status `async_launched`). It ends with the `<task-notification>` Claude Code writes when the
 * task ends, first queued (`queue-operation`) and then as a user line; either one counts. A task
 * Claude stops itself (TaskStop) gets no notice: the stop call's result ends it.
 * Tasks launched before `since` belong to an earlier run of Claude, whose tasks died with it.
 */
export class ClaudeBackground {
  /** tool_use id → what it starts, until its result arrives. */
  private readonly starting = new Map<string, Started>();
  /** tool_use id → the task it stops, until its result arrives. */
  private readonly stopping = new Map<string, string>();
  private readonly running = new Map<string, BackgroundTask>();

  constructor(private readonly since?: string) {}

  /** What runs now, oldest first. */
  get tasks(): BackgroundTask[] {
    return [...this.running.values()];
  }

  /** Reads one transcript line; returns whether [tasks] changed. Never throws. */
  push(line: unknown): boolean {
    if (!isRecord(line)) return false;
    if (line.type === "queue-operation") return this.ended(line.content);
    if (!isRecord(line.message)) return false;
    const blocks = Array.isArray(line.message.content)
      ? (line.message.content.filter(isRecord) as Block[])
      : [];
    if (line.type === "assistant") {
      for (const block of blocks) this.started(block);
      return false;
    }
    if (line.type !== "user") return false;
    if (typeof line.message.content === "string") return this.ended(line.message.content);
    let changed = false;
    for (const block of blocks) {
      if (block.type === "text") changed = this.ended(block.text) || changed;
      if (block.type === "tool_result") changed = this.launched(block, line) || changed;
    }
    return changed;
  }

  private started(block: Block): void {
    if (block.type !== "tool_use" || typeof block.id !== "string" || !isRecord(block.input)) {
      return;
    }
    const input = block.input;
    const described = typeof input.description === "string" ? input.description.trim() : "";
    if (typeof block.name === "string" && STOP_TOOLS.has(block.name)) {
      const id = input.task_id ?? input.shell_id;
      if (typeof id === "string") this.stopping.set(block.id, id);
    } else if (block.name === SHELL_TOOL) {
      // Only a result naming a background task makes a shell one.
      const command = typeof input.command === "string" ? input.command.trim() : "";
      const label = described || command;
      this.starting.set(block.id, { kind: "shell", label: truncate(label, MAX_LABEL) });
    } else if (block.name === AGENT_TOOL) {
      // Only a result saying it went async makes an agent a background task.
      this.starting.set(block.id, { kind: "agent", label: truncate(described, MAX_LABEL) });
    }
  }

  private launched(block: Block, line: Record<string, unknown>): boolean {
    const toolUseId = block.tool_use_id;
    if (typeof toolUseId !== "string") return false;
    const stopped = this.stopping.get(toolUseId);
    if (stopped !== undefined) {
      this.stopping.delete(toolUseId);
      return block.is_error !== true && this.running.delete(stopped);
    }
    const started = this.starting.get(toolUseId);
    if (started === undefined) return false;
    this.starting.delete(toolUseId);
    const id = taskIdOf(started.kind, line.toolUseResult);
    const at = typeof line.timestamp === "string" ? line.timestamp : undefined;
    if (id === undefined || at === undefined || block.is_error === true) return false;
    if (this.since !== undefined && Date.parse(at) < Date.parse(this.since)) return false;
    this.running.set(id, { id, kind: started.kind, label: started.label, startedAt: at });
    return true;
  }

  private ended(text: unknown): boolean {
    if (typeof text !== "string" || !text.includes("<task-notification>")) return false;
    let changed = false;
    for (const match of text.matchAll(TASK_ID)) {
      changed = this.running.delete(match[1] ?? "") || changed;
    }
    return changed;
  }
}

function taskIdOf(kind: BackgroundTask["kind"], result: unknown): string | undefined {
  if (!isRecord(result)) return undefined;
  if (kind === "shell") {
    return typeof result.backgroundTaskId === "string" ? result.backgroundTaskId : undefined;
  }
  if (result.status !== "async_launched") return undefined;
  return typeof result.agentId === "string" ? result.agentId : undefined;
}
