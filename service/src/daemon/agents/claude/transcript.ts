import type { ChatEvent, Pending } from "../../../protocol/index.js";
import { isRecord } from "../../../util/is-record.js";
import { questionFromAskUserInput } from "./question.js";
import { summarizeToolInput, truncate } from "../summarize.js";

/** Longest tool input or result carried in a chat event. */
const MAX_TOOL_TEXT = 4000;
const SUBAGENT_TOOL = "Agent";
const QUESTION_TOOL = "AskUserQuestion";
const DEFAULT_SUBAGENT = "general-purpose";
/** Claude Code's text for an interrupted turn: `… by user]` or `… by user for tool use]`. */
const INTERRUPTED = "[Request interrupted by user";

/** What Claude Code wraps around text it adds to a user line itself. */
const REMINDER = /<system-reminder>[\s\S]*?<\/system-reminder>/g;
const COMMAND_NAME = /<command-name>([\s\S]*?)<\/command-name>/;
const COMMAND_ARGS = /<command-args>([\s\S]*?)<\/command-args>/;
/** What a slash command printed, as Claude Code writes it after the command. */
const COMMAND_OUTPUT = /^<local-command-stdout>([\s\S]*)<\/local-command-stdout>$/;
/** Terminal colour and style codes. */
// eslint-disable-next-line no-control-regex -- matching an escape sequence is the point
const ANSI = /\u001b\[[0-9;]*[A-Za-z]/g;
/** Claude Code's stand-in for a command that printed nothing. */
const NO_CONTENT = "(no content)";
/** A user line that is one machine-made block, such as `<task-notification>…</task-notification>`. */
const MACHINE_BLOCK = /^<([a-z][a-z0-9]*(?:-[a-z0-9]+)+)>[\s\S]*<\/\1>$/;

type Block = Record<string, unknown>;
type QuestionPending = Extract<Pending, { kind: "question" }>;

/**
 * Turns the lines of one Claude Code transcript (the main session file or one sub-agent's file)
 * into chat events for one thread. Only `user` and `assistant` lines with a `message`, the
 * user's messages taken into a running turn and slash commands (`system` `local_command` lines)
 * produce events; every other line, known or not, is ignored. Text events take the line's `uuid`
 * as id; tool, sub-agent and question events take the tool_use id and are emitted again with
 * the same id (an upsert) when their tool_result arrives; a slash command, when its output does. Every event returned is a fresh object
 * that is never changed afterwards.
 *
 * A running sub-agent is threaded on its tool_use id until something links it to the thread of
 * its own transcript: the hub, when the sub-agent's file appears, or the tool result's
 * `toolUseResult.agentId`, which is final.
 */
export class ClaudeTranscriptNormalizer {
  /** Latest event of each tool_use still waiting for its result. */
  private readonly open = new Map<string, ChatEvent>();
  /** Running, unlinked Agent tool_use id → uuid of the assistant line holding it; oldest first. */
  private readonly unlinked = new Map<string, string>();
  private readonly links = new Map<string, string>();
  private lastAt: string | undefined;
  private lastText: string | undefined;
  private question: QuestionPending | undefined;
  /** Every line's uuid → its parent's, and each parent's children in order: the transcript's tree. */
  private readonly children = new Map<string, string[]>();
  /** Lines the user typed, by uuid. */
  private readonly typed = new Set<string>();
  /** The events each line emitted, as their dropped form, by the line's uuid. */
  private readonly emitted = new Map<string, ChatEvent[]>();
  /** The latest event, while it is a slash command the user ran: its output comes next. */
  private command: ChatEvent | undefined;
  /** Messages from other sessions already shown, by message id. */
  private readonly peers = new Set<string>();

  constructor(private readonly threadId: string) {}

  /** Text of the latest assistant text event. */
  get lastAssistantText(): string | undefined {
    return this.lastText;
  }

  /** The question of an AskUserQuestion call that has no result yet. */
  get pendingQuestion(): Pending | undefined {
    return this.question;
  }

  /** Agent tool_use id → the thread id of its sub-agent transcript (`agent-<id>`). */
  get subagentLinks(): ReadonlyMap<string, string> {
    return this.links;
  }

  /**
   * The events one transcript line produces or updates, in order; never throws. A line the user
   * typed whose parent already has a typed line under it replaces that line's branch, as when a
   * message is cancelled (Esc) before Claude answers and sent again: every event of the old branch
   * comes again first, marked `dropped`.
   */
  push(line: unknown): ChatEvent[] {
    const events = this.read(line);
    if (!isRecord(line) || typeof line.uuid !== "string") return events;
    const uuid = line.uuid;
    const parent = typeof line.parentUuid === "string" ? line.parentUuid : undefined;
    // A message taken into a running turn replaces nothing: Esc cannot take it back.
    // Another session's message is not the user's either.
    const isTyped =
      line.type === "user" &&
      events.some((e) => e.kind === "user" && e.id === uuid && e.from === undefined);
    const dropped: ChatEvent[] = [];
    if (parent !== undefined) {
      const siblings = this.children.get(parent) ?? [];
      if (isTyped) {
        for (const sibling of siblings) {
          if (this.typed.has(sibling)) dropped.push(...this.drop(sibling));
        }
      }
      this.children.set(parent, [...siblings, uuid]);
    }
    if (isTyped) this.typed.add(uuid);
    if (events.length > 0) {
      this.emitted.set(uuid, [
        ...(this.emitted.get(uuid) ?? []),
        ...events.map((e) => ({
          id: e.id,
          threadId: e.threadId,
          at: e.at,
          kind: e.kind,
          dropped: true,
        })),
      ]);
    }
    return [...dropped, ...events];
  }

  /** The dropped form of every event line [uuid] and the lines under it emitted; forgets them. */
  private drop(uuid: string): ChatEvent[] {
    const out: ChatEvent[] = [];
    const stack = [uuid];
    for (let at = stack.pop(); at !== undefined; at = stack.pop()) {
      out.push(...(this.emitted.get(at) ?? []));
      this.emitted.delete(at);
      this.typed.delete(at);
      stack.push(...(this.children.get(at) ?? []));
    }
    for (const event of out) {
      this.open.delete(event.id);
      this.unlinked.delete(event.id);
      if (this.question?.id === event.id) this.question = undefined;
    }
    return out;
  }

  private read(line: unknown): ChatEvent[] {
    if (!isRecord(line)) return [];
    const events = this.readLine(line);
    const output = this.commandOutput(line);
    if (output !== undefined) return output;
    if (events.length > 0) {
      const last = events[events.length - 1];
      this.command = last?.kind === "user" && isCommandLine(line) ? last : undefined;
    }
    return events;
  }

  private readLine(line: Record<string, unknown>): ChatEvent[] {
    if (line.type === "attachment") return this.queuedLine(line);
    if (line.type === "system") return this.commandLine(line);
    if (line.type !== "user" && line.type !== "assistant") return [];
    if (!isRecord(line.message)) return [];
    const at = typeof line.timestamp === "string" ? line.timestamp : this.fallbackTime();
    const uuid = typeof line.uuid === "string" ? line.uuid : undefined;
    if (line.type === "user") {
      const peer = this.peerMessage(line.origin, uuid, at);
      if (peer !== undefined) return peer;
    }
    const blocks = contentBlocks(line.message.content);
    // After /compact, Claude Code writes its summary of the conversation as a user line. The
    // user did not type it, and the terminal shows only "Compacted".
    const machine = line.isMeta === true || line.isCompactSummary === true;
    const events =
      line.type === "assistant"
        ? this.assistantLine(blocks, uuid, at)
        : this.userLine(blocks, uuid, at, line.toolUseResult, machine);
    if (events.length > 0) this.lastAt = at;
    return events;
  }

  /**
   * Links the first running, unlinked Agent call made by the assistant line `parentUuid` (the
   * `parentLastUuid` of a sub-agent file's `fork-context-ref` line) to `threadId`.
   */
  linkSubagentByParent(parentUuid: string, threadId: string): ChatEvent | undefined {
    for (const [id, lineUuid] of this.unlinked) {
      if (lineUuid === parentUuid) return this.link(id, threadId);
    }
    return undefined;
  }

  /** Links the oldest running, unlinked Agent call to `threadId` (fallback for no parent match). */
  linkNextSubagent(threadId: string): ChatEvent | undefined {
    const oldest = this.unlinked.keys().next();
    return oldest.done ? undefined : this.link(oldest.value, threadId);
  }

  private link(id: string, threadId: string): ChatEvent | undefined {
    // A thread belongs to one Agent call. A sub-agent file noticed after its call already
    // finished (and was linked by its result) must not be handed to another running call.
    if ([...this.links.values()].includes(threadId)) return undefined;
    const prev = this.open.get(id);
    if (prev?.subagent === undefined) return undefined;
    this.unlinked.delete(id);
    this.links.set(id, threadId);
    const next: ChatEvent = { ...prev, subagent: { ...prev.subagent, threadId } };
    this.open.set(id, next);
    return next;
  }

  private assistantLine(blocks: Block[], uuid: string | undefined, at: string): ChatEvent[] {
    const events: ChatEvent[] = [];
    const text = joinText(blocks);
    if (text !== undefined && uuid !== undefined) {
      events.push(this.event(uuid, at, "assistant", { text }));
      this.lastText = text;
    }
    for (const block of blocks) {
      if (block.type !== "tool_use") continue;
      if (typeof block.id !== "string" || typeof block.name !== "string") continue;
      const event = this.toolStart(block.id, block.name, block.input, at, uuid);
      this.open.set(block.id, event);
      events.push(event);
    }
    return events;
  }

  private toolStart(
    id: string,
    name: string,
    input: unknown,
    at: string,
    lineUuid: string | undefined,
  ): ChatEvent {
    if (name === SUBAGENT_TOOL) {
      const args = isRecord(input) ? input : {};
      this.unlinked.set(id, lineUuid ?? "");
      return this.event(id, at, "subagent", {
        subagent: {
          threadId: id,
          name: typeof args.subagent_type === "string" ? args.subagent_type : DEFAULT_SUBAGENT,
          task: typeof args.description === "string" ? args.description : "",
          status: "running",
          toolUses: 0,
        },
      });
    }
    const pending = name === QUESTION_TOOL ? questionFromAskUserInput(id, input) : undefined;
    if (pending !== undefined) {
      this.question = pending;
      return this.event(id, at, "question", { text: pending.text, pending });
    }
    const json = JSON.stringify(input);
    return this.event(id, at, "tool", {
      tool: {
        name,
        summary: summarizeToolInput(name, input),
        status: "running",
        ...(json !== undefined && { input: truncate(json, MAX_TOOL_TEXT) }),
      },
    });
  }

  /** A slash command Claude Code wrote as a `system` line (`/status`, `/rename`), as typed. */
  private commandLine(line: Record<string, unknown>): ChatEvent[] {
    if (line.subtype !== "local_command" || typeof line.content !== "string") return [];
    if (!COMMAND_NAME.test(line.content) || typeof line.uuid !== "string") return [];
    const text = typedByUser(line.content);
    if (text === undefined) return [];
    const at = typeof line.timestamp === "string" ? line.timestamp : this.fallbackTime();
    this.lastAt = at;
    return [this.event(line.uuid, at, "user", { text })];
  }

  /**
   * The last slash command again with what it printed added, when `line` is that output (a user or
   * `system` line holding only `<local-command-stdout>`); undefined for any other line. Output with
   * no command just before it, or with nothing in it, adds nothing.
   */
  private commandOutput(line: Record<string, unknown>): ChatEvent[] | undefined {
    const raw = line.type === "system" ? line.content : userText(line);
    if (typeof raw !== "string") return undefined;
    const printed = COMMAND_OUTPUT.exec(raw.trim())?.[1];
    if (printed === undefined) return undefined;
    const command = this.command;
    const text = cleanOutput(printed);
    if (command === undefined || text === undefined) return [];
    const output = command.output === undefined ? text : `${command.output}\n\n${text}`;
    this.command = { ...command, output: truncate(output, MAX_TOOL_TEXT) };
    return [this.command];
  }

  /**
   * A message the user sent while Claude worked. Claude Code takes it into the running turn and
   * writes it only as a `queued_command` attachment, never as a user line. Task notifications and
   * other sessions' messages come the same way, so only the user's own (`origin.kind` human) count.
   */
  private queuedLine(line: Record<string, unknown>): ChatEvent[] {
    const queued = line.attachment;
    if (!isRecord(queued) || queued.type !== "queued_command") return [];
    const at = typeof line.timestamp === "string" ? line.timestamp : this.fallbackTime();
    const uuid = typeof line.uuid === "string" ? line.uuid : undefined;
    const peer = this.peerMessage(queued.origin, uuid, at);
    if (peer !== undefined) return peer;
    if (!isRecord(queued.origin) || queued.origin.kind !== "human") return [];
    const text = typeof queued.prompt === "string" ? typedByUser(queued.prompt) : undefined;
    if (text === undefined || uuid === undefined) return [];
    this.lastAt = at;
    return [this.event(uuid, at, "user", { text })];
  }

  /**
   * A message another Claude session sent, from the `origin` (`kind` peer) Claude Code gives the
   * line: a user line when Claude was idle, a `queued_command` attachment when it was working.
   * Undefined when `origin` is not one; no events for a message already shown.
   */
  private peerMessage(
    origin: unknown,
    uuid: string | undefined,
    at: string,
  ): ChatEvent[] | undefined {
    if (!isRecord(origin) || origin.kind !== "peer") return undefined;
    const text = typeof origin.body === "string" ? origin.body.trim() : "";
    if (text === "" || uuid === undefined) return [];
    const key = typeof origin.msg_id === "string" ? origin.msg_id : uuid;
    if (this.peers.has(key)) return [];
    this.peers.add(key);
    const from =
      typeof origin.name === "string" && origin.name.trim() !== ""
        ? origin.name.trim()
        : "Another session";
    this.lastAt = at;
    return [this.event(uuid, at, "user", { text, from })];
  }

  private userLine(
    blocks: Block[],
    uuid: string | undefined,
    at: string,
    toolUseResult: unknown,
    meta: boolean,
  ): ChatEvent[] {
    const events: ChatEvent[] = [];
    // A meta line is Claude Code's own, never something the user typed.
    const text = meta ? undefined : typedByUser(joinText(blocks));
    if (text !== undefined && uuid !== undefined)
      events.push(this.event(uuid, at, "user", { text }));
    const results = blocks.filter((b) => b.type === "tool_result");
    // `toolUseResult` describes the line's one tool result; with several it is ambiguous.
    const agentId = results.length === 1 ? agentIdOf(toolUseResult) : undefined;
    for (const block of results) {
      if (typeof block.tool_use_id !== "string") continue;
      const done = this.toolResult(block.tool_use_id, block, agentId, toolUseResult);
      if (done !== undefined) events.push(done);
    }
    return events;
  }

  private toolResult(
    id: string,
    block: Block,
    agentId: string | undefined,
    toolUseResult: unknown,
  ): ChatEvent | undefined {
    const prev = this.open.get(id);
    if (prev === undefined) return undefined;
    this.open.delete(id);
    this.unlinked.delete(id);
    const failed = block.is_error === true;
    if (prev.subagent !== undefined) {
      if (agentId !== undefined) this.links.set(id, `agent-${agentId}`);
      const threadId = this.links.get(id) ?? prev.subagent.threadId;
      const status = failed ? "error" : "done";
      return { ...prev, subagent: { ...prev.subagent, threadId, status } };
    }
    if (prev.kind === "question") {
      if (this.question?.id === id) this.question = undefined;
      const answered = { ...prev };
      delete answered.pending;
      const answer = failed ? undefined : answerOf(toolUseResult, prev.text);
      if (answer !== undefined) answered.text = `${prev.text ?? ""}\n\n**Answer:** ${answer}`;
      return answered;
    }
    if (prev.tool === undefined) return undefined;
    const result = resultText(block.content);
    return {
      ...prev,
      tool: {
        ...prev.tool,
        status: failed ? "error" : "ok",
        ...(result !== undefined && { result: truncate(result, MAX_TOOL_TEXT) }),
      },
    };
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

/**
 * Whether a transcript line is the user line Claude Code writes when the user interrupts a turn
 * (Esc): `[Request interrupted by user]`, or `[Request interrupted by user for tool use]`. No Stop
 * hook runs for such a turn, so this line is the only sign that it ended.
 */
export function isInterruptLine(line: unknown): boolean {
  if (!isRecord(line) || line.type !== "user" || !isRecord(line.message)) return false;
  return contentBlocks(line.message.content).some(
    (b) => b.type === "text" && typeof b.text === "string" && b.text.startsWith(INTERRUPTED),
  );
}

/** The permission mode Claude Code was in when it wrote a user line (`permissionMode`). */
/** The name the user gave the conversation in Claude (`/rename`), from a `custom-title` line. */
export function customTitleOf(line: unknown): string | undefined {
  if (!isRecord(line) || line.type !== "custom-title") return undefined;
  return typeof line.customTitle === "string" ? line.customTitle : undefined;
}

export function permissionModeOf(line: unknown): string | undefined {
  if (!isRecord(line) || line.type !== "user") return undefined;
  return typeof line.permissionMode === "string" ? line.permissionMode : undefined;
}

/**
 * What the user typed in a user line's text, or undefined when the line holds nothing of theirs:
 * reminders are cut out, a slash command reads as typed (`/model opus`), and a line that is one
 * machine-made block (a sub-agent's hand-back, a task notification, a command's output) is dropped.
 */
export function typedByUser(text: string | undefined): string | undefined {
  if (text === undefined) return undefined;
  const command = COMMAND_NAME.exec(text)?.[1]?.trim();
  if (command !== undefined && command !== "") {
    const args = COMMAND_ARGS.exec(text)?.[1]?.trim() ?? "";
    return args === "" ? command : `${command} ${args}`;
  }
  const typed = text.replace(REMINDER, "").trim();
  if (typed === "" || MACHINE_BLOCK.test(typed)) return undefined;
  return typed;
}

/**
 * The answer given to an AskUserQuestion, from the tool result's `answers` (question → answer):
 * the answer to `question` alone when it is the only one, else each as `question: answer`.
 */
function answerOf(toolUseResult: unknown, question: string | undefined): string | undefined {
  if (!isRecord(toolUseResult) || !isRecord(toolUseResult.answers)) return undefined;
  const answers = Object.entries(toolUseResult.answers).filter(
    (e): e is [string, string] => typeof e[1] === "string" && e[1].trim() !== "",
  );
  if (answers.length === 0) return undefined;
  const [first] = answers;
  if (
    answers.length === 1 &&
    first !== undefined &&
    (question === undefined || first[0] === question)
  ) {
    return first[1];
  }
  return answers.map(([q, a]) => `${q}: ${a}`).join("; ");
}

/** Whether a line is a slash command the user ran (`<command-name>` in its text). */
function isCommandLine(line: Record<string, unknown>): boolean {
  const raw = line.type === "system" ? line.content : userText(line);
  return typeof raw === "string" && COMMAND_NAME.test(raw);
}

/** A user line's text blocks joined, or undefined for any other line. */
function userText(line: Record<string, unknown>): string | undefined {
  if (line.type !== "user" || !isRecord(line.message)) return undefined;
  return joinText(contentBlocks(line.message.content));
}

/** A command's printed text without terminal colours, or undefined when it says nothing. */
function cleanOutput(printed: string): string | undefined {
  const text = printed.replace(ANSI, "").replace(/\r\n/g, "\n").trim();
  return text === "" || text === NO_CONTENT ? undefined : text;
}

/** A message's content as blocks: a plain string is one text block. */
function contentBlocks(content: unknown): Block[] {
  if (typeof content === "string") return [{ type: "text", text: content }];
  return Array.isArray(content) ? content.filter(isRecord) : [];
}

/** The non-blank text blocks joined by a blank line, or undefined when there are none. */
function joinText(blocks: Block[]): string | undefined {
  const texts = blocks
    .filter((b) => b.type === "text" && typeof b.text === "string" && b.text.trim() !== "")
    .map((b) => b.text as string);
  return texts.length > 0 ? texts.join("\n\n") : undefined;
}

function resultText(content: unknown): string | undefined {
  if (typeof content === "string") return content;
  return Array.isArray(content) ? (joinText(content.filter(isRecord)) ?? "") : undefined;
}

function agentIdOf(toolUseResult: unknown): string | undefined {
  if (!isRecord(toolUseResult)) return undefined;
  return typeof toolUseResult.agentId === "string" ? toolUseResult.agentId : undefined;
}
