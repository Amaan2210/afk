import type { ChatEvent, Pending, Strip } from "../../../protocol/index.js";
import { isRecord } from "../../../util/is-record.js";
import type { AgentSignal } from "../../sessions/state.js";
import { truncate } from "../summarize.js";
import {
  ASYNC_QUESTION_TOOL,
  codexQuestionFrom,
  QUESTION_TOOLS,
  questionRepliesOf,
  type QuestionReply,
} from "./question.js";
import { describeArgs, failed, isNumber, joinText, outputText } from "./rollout-parts.js";

/** Longest tool input or result carried in a chat event. */
const MAX_TOOL_TEXT = 4000;
const UNKNOWN_TOOL = "unknown";
/** Codex's tool that starts a sub-agent; it returns the new agent's path at once. */
const SPAWN_TOOL = "spawn_agent";
/**
 * Codex injects these as user-role messages; they are not something the user typed. A
 * `<turn_aborted>` note follows each turn the user stopped.
 */
const INJECTED_PREFIXES = [
  "<environment_context>",
  "<user_instructions>",
  "<turn_aborted>",
  "# AGENTS.md instructions for ",
  "<recommended_plugins>",
  "<skill>",
  "<subagent_notification>",
];

export interface RolloutMeta {
  threadId?: string;
  cwd?: string;
  model?: string;
}

export interface RolloutResult {
  events: ChatEvent[];
  signals: AgentSignal[];
  strip?: Strip;
  meta?: RolloutMeta;
}

type Record_ = Record<string, unknown>;
type QuestionPending = Extract<Pending, { kind: "question" }>;

/** A question call still waiting for answers: its event, and each question's answer so far. */
interface OpenQuestion {
  event: ChatEvent & { pending: QuestionPending };
  async: boolean;
  answers: (string | undefined)[];
}

/**
 * Turns the lines of one Codex rollout file into chat events, signals, a status strip and session
 * meta. Only the line and payload types handled below produce output; every other one, known or
 * not, is ignored and nothing here throws. Message events take `ord-<ordinal>` as id; tool events
 * take the call_id and are emitted again with the same id (an upsert) when the output arrives.
 * Every event returned is a fresh object that is never changed afterwards.
 */
export class CodexRolloutNormalizer {
  /** Latest event of each tool call still waiting for its output. */
  private readonly open = new Map<string, ChatEvent>();
  /** The events of each turn so far, by id, latest form; a rollback takes turns off the end. */
  private readonly turns: Map<string, ChatEvent>[] = [];
  private question: OpenQuestion | undefined;
  /** Sub-agent events by their call id, latest form. */
  private readonly subagents = new Map<string, ChatEvent>();
  /** The call id of each spawned sub-agent, by the agent path its spawn returned. */
  private readonly agentPaths = new Map<string, string>();
  private lines = 0;
  private lastAt: string | undefined;
  private lastText: string | undefined;
  private model: string | undefined;
  private contextSize: number | undefined;

  constructor(private readonly threadId: string = "main") {}

  /** The question of a Codex question call that is not answered yet. */
  get pendingQuestion(): Pending | undefined {
    return this.question?.event.pending;
  }

  /** Text of the latest assistant message. */
  get lastAssistantText(): string | undefined {
    return this.lastText;
  }

  push(line: unknown): RolloutResult {
    const out: RolloutResult = { events: [], signals: [] };
    this.lines += 1;
    if (!isRecord(line) || !isRecord(line.payload)) return out;
    const at = typeof line.timestamp === "string" ? line.timestamp : this.fallbackTime();
    this.lastAt = at;
    const payload = line.payload;
    switch (line.type) {
      case "session_meta":
        this.sessionMeta(payload, out);
        break;
      case "turn_context":
        this.turnContext(payload, out);
        break;
      case "event_msg":
        this.eventMsg(payload, at, out);
        break;
      case "token_usage_record":
        this.recordUsage(payload.usage, undefined, at, out);
        break;
      case "response_item":
        this.responseItem(payload, line.ordinal, at, out);
        break;
      default:
        break;
    }
    const turn = this.turns.at(-1);
    for (const event of out.events) if (event.dropped !== true) turn?.set(event.id, event);
    return out;
  }

  private sessionMeta(payload: Record_, out: RolloutResult): void {
    const meta: RolloutMeta = {};
    if (typeof payload.id === "string") meta.threadId = payload.id;
    if (typeof payload.cwd === "string") meta.cwd = payload.cwd;
    if (typeof payload.model === "string") {
      meta.model = payload.model;
      this.model = payload.model;
    }
    if (Object.keys(meta).length > 0) out.meta = meta;
  }

  private turnContext(payload: Record_, out: RolloutResult): void {
    const meta: RolloutMeta = {};
    if (typeof payload.cwd === "string") meta.cwd = payload.cwd;
    if (typeof payload.model === "string") {
      meta.model = payload.model;
      this.model = payload.model;
    }
    if (Object.keys(meta).length > 0) out.meta = meta;
  }

  private eventMsg(payload: Record_, at: string, out: RolloutResult): void {
    switch (payload.type) {
      case "task_started":
        this.turns.push(new Map());
        this.rememberContextSize(payload.model_context_window);
        out.signals.push({ kind: "turn_start" });
        break;
      // The user interrupted the turn (Ctrl+C or Esc): no task_complete follows.
      case "turn_aborted":
        out.signals.push({ kind: "turn_abort" });
        break;
      // Esc before a reply, or going back to edit an earlier message: Codex forgets the last
      // turns, and puts the stopped message back in its input box.
      case "thread_rolled_back":
        if (isNumber(payload.num_turns)) this.rollBack(payload.num_turns, out);
        break;
      case "task_complete": {
        const last = payload.last_agent_message;
        out.signals.push(
          typeof last === "string" ? { kind: "turn_end", lastMessage: last } : { kind: "turn_end" },
        );
        break;
      }
      case "token_count": {
        if (!isRecord(payload.info)) break;
        this.rememberContextSize(payload.info.model_context_window);
        this.recordUsage(payload.info.total_token_usage, payload.info.last_token_usage, at, out);
        break;
      }
      default:
        break;
    }
  }

  /** A spawn_agent call: a sub-agent row, running until its own rollout says it is done. */
  private subagentStart(
    name: unknown,
    args: unknown,
    id: unknown,
    at: string,
    out: RolloutResult,
  ): boolean {
    if (name !== SPAWN_TOOL || typeof id !== "string") return false;
    const input = typeof args === "string" ? parseJson(args) : args;
    const task = isRecord(input) && typeof input.task_name === "string" ? input.task_name : "";
    const event = this.event(id, at, "subagent", {
      subagent: { threadId: id, name: task || "sub-agent", task, status: "running", toolUses: 0 },
    });
    this.subagents.set(id, event);
    out.events.push(event);
    return true;
  }

  /** The spawn's output names the new agent's path, by which its rollout is found. */
  private subagentSpawned(id: string, output: unknown): void {
    const parsed = parseJson(outputText(output) ?? "");
    const path =
      isRecord(parsed) && typeof parsed.task_name === "string" ? parsed.task_name : undefined;
    if (path !== undefined) this.agentPaths.set(path, id);
  }

  /**
   * Points the sub-agent row spawned as [agentPath] at its rollout's thread, with its nickname;
   * undefined when no spawn here returned that path.
   */
  linkSubagent(agentPath: string, threadId: string, nickname?: string): ChatEvent | undefined {
    const id = this.agentPaths.get(agentPath);
    const prev = id === undefined ? undefined : this.subagents.get(id);
    if (prev?.subagent === undefined) return undefined;
    const name = nickname
      ? `${nickname} (${prev.subagent.task || "sub-agent"})`
      : prev.subagent.name;
    return this.updateSubagent(prev, { threadId, name });
  }

  /** The sub-agent row of thread [threadId], updated; undefined when none points at it. */
  updateSubagentOf(
    threadId: string,
    change: Partial<NonNullable<ChatEvent["subagent"]>>,
  ): ChatEvent | undefined {
    for (const event of this.subagents.values()) {
      if (event.subagent?.threadId === threadId) return this.updateSubagent(event, change);
    }
    return undefined;
  }

  private updateSubagent(
    prev: ChatEvent,
    change: Partial<NonNullable<ChatEvent["subagent"]>>,
  ): ChatEvent | undefined {
    if (prev.subagent === undefined) return undefined;
    const next: ChatEvent = { ...prev, subagent: { ...prev.subagent, ...change } };
    this.subagents.set(prev.id, next);
    return next;
  }

  /** A question call opens a question card and asks the session for an answer. */
  private questionStart(
    name: unknown,
    args: unknown,
    id: unknown,
    at: string,
    out: RolloutResult,
  ): boolean {
    if (typeof name !== "string" || !QUESTION_TOOLS.has(name) || typeof id !== "string") {
      return false;
    }
    const pending = codexQuestionFrom(id, args);
    if (pending === undefined) return false;
    if (this.question !== undefined) this.questionDone(undefined, out);
    const event = this.event(id, at, "question", {
      text: pending.text,
      pending,
    }) as OpenQuestion["event"];
    this.question = {
      event,
      async: name === ASYNC_QUESTION_TOOL,
      answers: new Array<string | undefined>(1 + (pending.more?.length ?? 0)).fill(undefined),
    };
    out.events.push(event);
    out.signals.push({ kind: "pending", pending });
    return true;
  }

  /** Answers to the open question; the last one closes it. */
  private questionReplies(replies: QuestionReply[], out: RolloutResult): void {
    const open = this.question;
    if (open === undefined) return;
    for (const r of replies) {
      if (r.callId === open.event.id && r.index >= 0 && r.index < open.answers.length) {
        open.answers[r.index] = r.answer;
      }
    }
    if (open.answers.every((a) => a !== undefined)) this.questionDone(undefined, out);
  }

  /**
   * Closes the open question: its card shows the answers ([output] for a call that returned them)
   * and the session stops waiting.
   */
  private questionDone(output: string | undefined, out: RolloutResult): void {
    const open = this.question;
    if (open === undefined) return;
    this.question = undefined;
    const { pending, ...done } = open.event;
    const texts = [pending, ...(pending.more ?? [])].map((item) => item.text);
    const given = open.answers.flatMap((a, i) => (a === undefined ? [] : [[texts[i], a] as const]));
    const answer =
      output ??
      (given.length === 1 && texts.length === 1
        ? given[0]?.[1]
        : given.map(([q, a]) => `${q}: ${a}`).join("; "));
    if (answer !== undefined && answer !== "") {
      done.text = `${done.text ?? ""}\n\n**Answer:** ${answer}`;
    }
    out.events.push(done);
    out.signals.push({ kind: "pending_cleared", pendingId: pending.id });
  }

  /** The dropped form of every event of the last [count] turns, which are forgotten. */
  private rollBack(count: number, out: RolloutResult): void {
    const gone = this.turns.splice(Math.max(0, this.turns.length - count));
    for (const turn of gone) {
      for (const event of turn.values()) {
        this.open.delete(event.id);
        if (this.question?.event.id === event.id) {
          this.question = undefined;
          out.signals.push({ kind: "pending_cleared", pendingId: event.id });
        }
        out.events.push({ ...event, dropped: true });
      }
    }
  }

  private rememberContextSize(value: unknown): void {
    if (typeof value === "number" && Number.isFinite(value) && value > 0) this.contextSize = value;
  }

  /**
   * A strip from the session's usage totals (`input_tokens`, `output_tokens`) and the latest
   * request's usage, whose `total_tokens` is what the context holds now. The session totals keep
   * growing past the context size, so they only stand in when the latest usage is absent.
   */
  private recordUsage(usage: unknown, last: unknown, at: string, out: RolloutResult): void {
    if (!isRecord(usage)) return;
    const strip: Strip = { at };
    if (this.model !== undefined) strip.model = { id: this.model, name: this.model };
    if (this.contextSize !== undefined) strip.contextSize = this.contextSize;
    if (isNumber(usage.input_tokens)) strip.tokensIn = usage.input_tokens;
    if (isNumber(usage.output_tokens)) strip.tokensOut = usage.output_tokens;
    const inContext =
      isRecord(last) && isNumber(last.total_tokens) ? last.total_tokens : usage.total_tokens;
    if (isNumber(inContext)) {
      strip.contextUsedTokens = inContext;
      if (this.contextSize !== undefined) {
        strip.contextUsedPct = Math.min(100, (inContext / this.contextSize) * 100);
      }
    }
    out.strip = strip;
  }

  private responseItem(payload: Record_, ordinal: unknown, at: string, out: RolloutResult): void {
    switch (payload.type) {
      case "message":
        this.message(payload, ordinal, at, out);
        break;
      case "function_call":
        if (this.subagentStart(payload.name, payload.arguments, payload.call_id, at, out)) break;
        if (!this.questionStart(payload.name, payload.arguments, payload.call_id, at, out)) {
          this.toolStart(payload.name, payload.arguments, payload.call_id, at, out);
        }
        break;
      case "custom_tool_call":
        this.toolStart(payload.name, payload.input, payload.call_id, at, out);
        break;
      case "function_call_output":
      case "custom_tool_call_output":
        this.toolOutput(payload.call_id, payload.output, at, out);
        break;
      default:
        break;
    }
  }

  private message(payload: Record_, ordinal: unknown, at: string, out: RolloutResult): void {
    if (payload.role !== "user" && payload.role !== "assistant") return;
    const text = joinText(payload.content);
    if (text === undefined) return;
    if (payload.role === "user") {
      const replies = questionRepliesOf(text);
      if (replies !== undefined) return this.questionReplies(replies, out);
      const head = text.trimStart();
      if (INJECTED_PREFIXES.some((prefix) => head.startsWith(prefix))) return;
    } else {
      this.lastText = text;
    }
    const id = `ord-${typeof ordinal === "number" ? ordinal : this.lines}`;
    out.events.push(this.event(id, at, payload.role, { text }));
  }

  private toolStart(
    name: unknown,
    args: unknown,
    id: unknown,
    at: string,
    out: RolloutResult,
  ): void {
    if (typeof name !== "string" || typeof id !== "string") return;
    const { summary, raw } = describeArgs(name, args);
    const event = this.event(id, at, "tool", {
      tool: {
        name,
        summary,
        status: "running",
        ...(raw !== undefined && { input: truncate(raw, MAX_TOOL_TEXT) }),
      },
    });
    this.open.set(id, event);
    out.events.push(event);
  }

  private toolOutput(id: unknown, output: unknown, at: string, out: RolloutResult): void {
    if (typeof id !== "string") return;
    if (this.subagents.has(id)) return this.subagentSpawned(id, output);
    if (this.question?.event.id === id) {
      // The async tool returns at once; its answers come later, as user messages.
      if (!this.question.async) this.questionDone(outputText(output), out);
      return;
    }
    const prev =
      this.open.get(id) ??
      this.event(id, at, "tool", { tool: { name: UNKNOWN_TOOL, summary: "", status: "running" } });
    if (prev.tool === undefined) return;
    this.open.delete(id);
    const result = outputText(output);
    const done: ChatEvent = {
      ...prev,
      tool: {
        ...prev.tool,
        status: failed(output) ? "error" : "ok",
        ...(result !== undefined && { result: truncate(result, MAX_TOOL_TEXT) }),
      },
    };
    out.events.push(done);
  }

  private event(
    id: string,
    at: string,
    kind: ChatEvent["kind"],
    fields: Partial<ChatEvent>,
  ): ChatEvent {
    return { id, threadId: this.threadId, at, kind, ...fields };
  }

  private fallbackTime(): string {
    return this.lastAt ?? new Date().toISOString();
  }
}

function parseJson(text: string): unknown {
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return undefined;
  }
}
