import { dirname, join } from "node:path";
import type { BackgroundTask, ChatEvent, Strip } from "../../protocol/index.js";
import type { AgentSignal } from "../sessions/state.js";
import { ClaudeBackground } from "./claude/background.js";
import { parentUuidOf, subagentDirFor, SubagentWatcher } from "./claude/subagents.js";
import {
  ClaudeTranscriptNormalizer,
  isInterruptLine,
  customTitleOf,
  permissionModeOf,
} from "./claude/transcript.js";
import { sessionIndexFor, threadNameOf } from "./codex/locate.js";
import { CodexShells } from "./codex/background.js";
import { CodexSubagentWatcher, type CodexChild } from "./codex/subagents.js";
import { CodexRolloutNormalizer, type RolloutMeta } from "./codex/rollout.js";
import { MAIN_THREAD, type AttachedSource } from "./hub-session.js";
import { JsonlTailer } from "./tail.js";

/** Where a source delivers what it reads. The hub binds one to each session. */
export interface SourceSink {
  /** How long to wait between two looks at a file, asked before every wait. */
  readonly pollMs: () => number;
  /** `live`: the event comes from a line appended after its file was first read to the end. */
  chat(threadId: string, event: ChatEvent, live: boolean): void;
  /** A thread's file was truncated or replaced: its history is about to be read again. */
  clear(threadId: string): void;
  thread(threadId: string): void;
  /** A signal from a line appended after the source caught up; never from a replayed one. */
  signal(signal: AgentSignal): void;
  strip(strip: Strip): void;
  meta(meta: RolloutMeta): void;
  /** Claude's permission mode, from each prompt it writes; Shift+Tab changes it between prompts. */
  permissionMode(mode: string): void;
  /** The agent's own name for the conversation. */
  title(title: string): void;
  /** What the agent runs in the background now, whenever that changes. */
  background(tasks: BackgroundTask[]): void;
  error(err: Error): void;
}

interface ThreadHandlers {
  /** `live` is false for lines that were already in the file when reading (re)started. */
  line(obj: unknown, live: boolean): void;
  /** The file shrank and will be replayed from its start. */
  reset(): void;
  /** Every line the file held when reading (re)started has been read. */
  caughtUp?(): void;
}

/** Tails one thread's JSONL file and tells the lines it replays from the ones appended later. */
class ThreadTail {
  private readonly tailer: JsonlTailer;
  private replaying = true;

  constructor(path: string, sink: SourceSink, handlers: ThreadHandlers) {
    this.tailer = new JsonlTailer(path, { pollMs: sink.pollMs });
    this.tailer.on("line", (obj) => handlers.line(obj, !this.replaying));
    this.tailer.on("caughtUp", () => {
      if (!this.replaying) return;
      this.replaying = false;
      handlers.caughtUp?.();
    });
    this.tailer.on("reset", () => {
      this.replaying = true;
      handlers.reset();
    });
    this.tailer.on("error", (err) => sink.error(err));
  }

  start(): void {
    this.tailer.start();
  }

  stop(): void {
    this.tailer.stop();
  }

  drain(): void {
    this.tailer.drain();
  }
}

/**
 * A Claude Code transcript and its sub-agents' transcripts, each its own thread. Only the main
 * transcript yields signals: an AskUserQuestion opening or closing changes the session's pending,
 * and an interrupt line aborts the turn. Sub-agents start and stop through hooks, not here.
 */
export class ClaudeSource implements AttachedSource {
  private main = new ClaudeTranscriptNormalizer(MAIN_THREAD);
  private background: ClaudeBackground;
  private readonly mainTail: ThreadTail;
  private readonly watcher: SubagentWatcher;
  private readonly subagentTails: ThreadTail[] = [];

  /** `since`: when the session started, as an ISO time; older background tasks are not its own. */
  constructor(
    transcriptPath: string,
    private readonly sink: SourceSink,
    private readonly since?: string,
  ) {
    this.background = new ClaudeBackground(since);
    this.mainTail = new ThreadTail(transcriptPath, sink, {
      line: (obj, live) => this.mainLine(obj, live),
      reset: () => {
        sink.clear(MAIN_THREAD);
        this.main = new ClaudeTranscriptNormalizer(MAIN_THREAD);
        this.background = new ClaudeBackground(this.since);
        sink.background([]);
      },
      // The lines first read settle what still runs: said once, not line by line.
      caughtUp: () => sink.background(this.background.tasks),
    });
    this.watcher = new SubagentWatcher(subagentDirFor(transcriptPath), sink.pollMs);
    this.watcher.on("file", (path, threadId) => this.addSubagent(path, threadId));
  }

  get lastAssistantText(): string | undefined {
    return this.main.lastAssistantText;
  }

  /** The main transcript is read first, so its Agent calls are known when a sub-agent's file is. */
  start(): void {
    this.mainTail.start();
    this.watcher.start();
  }

  stop(): void {
    this.mainTail.stop();
    this.watcher.stop();
    for (const tail of this.subagentTails) tail.stop();
  }

  flush(): void {
    this.mainTail.drain();
    for (const tail of this.subagentTails) tail.drain();
  }

  private mainLine(obj: unknown, live: boolean): void {
    const before = this.main.pendingQuestion;
    for (const event of this.main.push(obj)) this.sink.chat(MAIN_THREAD, event, live);
    const after = this.main.pendingQuestion;
    const backgroundChanged = this.background.push(obj);
    // Read from the history too: a resumed conversation's name sits in the lines already there.
    const title = customTitleOf(obj);
    if (title !== undefined) this.sink.title(title);
    if (!live) return;
    if (backgroundChanged) this.sink.background(this.background.tasks);
    if (after?.id !== before?.id) {
      if (after !== undefined) this.sink.signal({ kind: "pending", pending: after });
      else if (before !== undefined)
        this.sink.signal({ kind: "pending_cleared", pendingId: before.id });
    }
    if (isInterruptLine(obj)) this.sink.signal({ kind: "turn_abort" });
    const mode = permissionModeOf(obj);
    if (mode !== undefined) this.sink.permissionMode(mode);
  }

  private addSubagent(path: string, threadId: string): void {
    this.sink.thread(threadId);
    let normalizer = new ClaudeTranscriptNormalizer(threadId);
    let first = true;
    const tail = new ThreadTail(path, this.sink, {
      line: (obj, live) => {
        if (first) this.link(threadId, obj);
        first = false;
        for (const event of normalizer.push(obj)) this.sink.chat(threadId, event, live);
      },
      reset: () => {
        this.sink.clear(threadId);
        normalizer = new ClaudeTranscriptNormalizer(threadId);
      },
    });
    this.subagentTails.push(tail);
    tail.start();
  }

  /**
   * Points the main thread's running Agent call at the thread whose file starts with `line`: the
   * call its `fork-context-ref` names, else the oldest one not yet linked. The main transcript is
   * read first, as the call that started the sub-agent may have been written since its last poll.
   */
  private link(threadId: string, line: unknown): void {
    this.mainTail.drain();
    const parentUuid = parentUuidOf(line);
    let linked: ChatEvent | undefined;
    if (parentUuid !== undefined) linked = this.main.linkSubagentByParent(parentUuid, threadId);
    linked ??= this.main.linkNextSubagent(threadId);
    if (linked !== undefined) this.sink.chat(MAIN_THREAD, linked, false);
  }
}

/** A Codex rollout file: one thread, plus the turn signals, strips and meta it reports. */
export class CodexSource implements AttachedSource {
  private rollout = new CodexRolloutNormalizer(MAIN_THREAD);
  private readonly tail: ThreadTail;
  /** The last turn signal among the lines first read, and its line's time; until all are read. */
  private replayedTurn: { kind: AgentSignal["kind"]; at: number } | undefined;
  private firstRead = true;
  /** Codex's list of conversation names, read for this rollout's thread; none outside a Codex home. */
  private readonly names: JsonlTailer | undefined;
  /** Finds the rollouts of the sub-agents this thread spawns; none outside a Codex home. */
  private readonly children: CodexSubagentWatcher | undefined;
  private readonly childTails: ThreadTail[] = [];
  /** Sub-agents found before the spawn that names them was read. */
  private unlinked: CodexChild[] = [];
  /** Each sub-agent's label and start, while its turn runs. */
  private readonly running = new Map<string, BackgroundTask>();
  /** The commands the session left running. */
  private shells: CodexShells;
  /** How each sub-agent's last turn ended. */
  private readonly ended = new Map<string, "done" | "error">();

  /** `since`: when the session started, as an ISO time; an older open turn is not its own. */
  constructor(
    rolloutPath: string,
    private readonly sink: SourceSink,
    private readonly since?: string,
  ) {
    this.tail = new ThreadTail(rolloutPath, sink, {
      line: (obj, live) => this.line(obj, live),
      reset: () => {
        sink.clear(MAIN_THREAD);
        this.rollout = new CodexRolloutNormalizer(MAIN_THREAD);
        this.shells = new CodexShells(since);
      },
      caughtUp: () => this.caughtUp(),
    });
    this.shells = new CodexShells(since);
    this.names = namesTailer(rolloutPath, sink);
    const index = sessionIndexFor(rolloutPath);
    if (index !== undefined) {
      const sessionsDir = join(dirname(index.indexPath), "sessions");
      const started = since === undefined ? new Date() : new Date(since);
      this.children = new CodexSubagentWatcher(
        sessionsDir,
        index.threadId,
        Number.isNaN(started.getTime()) ? new Date() : started,
        () => sink.pollMs() * CHILD_POLL_FACTOR,
      );
      this.children.on("child", (child) => this.addChild(child));
    }
  }

  get lastAssistantText(): string | undefined {
    return this.rollout.lastAssistantText;
  }

  start(): void {
    this.tail.start();
    this.names?.start();
    this.children?.start();
  }

  stop(): void {
    this.tail.stop();
    this.names?.stop();
    this.children?.stop();
    for (const tail of this.childTails) tail.stop();
  }

  flush(): void {
    this.tail.drain();
    for (const tail of this.childTails) tail.drain();
  }

  /** A sub-agent's rollout: its own thread, and the parent's row for it points there. */
  private addChild(child: CodexChild): void {
    this.sink.thread(child.threadId);
    this.unlinked.push(child);
    this.linkChildren();
    let normalizer = new CodexRolloutNormalizer(child.threadId);
    const label = child.nickname ?? child.agentPath ?? "sub-agent";
    const tail = new ThreadTail(child.path, this.sink, {
      line: (obj, live) => {
        const { events, signals } = normalizer.push(obj);
        for (const event of events) this.sink.chat(child.threadId, event, live);
        for (const signal of signals) this.childSignal(child.threadId, label, signal.kind, obj);
      },
      reset: () => {
        this.sink.clear(child.threadId);
        normalizer = new CodexRolloutNormalizer(child.threadId);
      },
    });
    this.childTails.push(tail);
    tail.start();
  }

  /** A sub-agent runs while its turn does; its row and the background list follow. */
  private childSignal(
    threadId: string,
    label: string,
    kind: AgentSignal["kind"],
    obj: unknown,
  ): void {
    if (kind === "turn_start") {
      const at = (obj as { timestamp?: unknown } | null)?.timestamp;
      const startedAt = typeof at === "string" ? at : new Date().toISOString();
      this.running.set(threadId, { id: threadId, kind: "agent", label, startedAt });
      this.ended.delete(threadId);
      this.childStatus(threadId, "running");
    } else if (kind === "turn_end" || kind === "turn_abort") {
      const status = kind === "turn_end" ? "done" : "error";
      this.running.delete(threadId);
      this.ended.set(threadId, status);
      this.childStatus(threadId, status);
    } else {
      return;
    }
    this.publishBackground();
  }

  /** What runs in the background: the commands left running, then the sub-agents at work. */
  private publishBackground(): void {
    this.sink.background([...this.shells.tasks, ...this.running.values()]);
  }

  private childStatus(threadId: string, status: "running" | "done" | "error"): void {
    const updated = this.rollout.updateSubagentOf(threadId, { status });
    if (updated !== undefined) this.sink.chat(MAIN_THREAD, updated, false);
  }

  /** Links each sub-agent found so far whose spawn has been read. */
  private linkChildren(): void {
    if (this.unlinked.length === 0) return;
    this.unlinked = this.unlinked.filter((child) => {
      if (child.agentPath === undefined) return false;
      const linked = this.rollout.linkSubagent(child.agentPath, child.threadId, child.nickname);
      if (linked === undefined) return true;
      const ended = this.running.has(child.threadId) ? undefined : this.ended.get(child.threadId);
      const shown =
        ended === undefined
          ? linked
          : this.rollout.updateSubagentOf(child.threadId, { status: ended });
      this.sink.chat(MAIN_THREAD, shown ?? linked, false);
      return false;
    });
  }

  private line(obj: unknown, live: boolean): void {
    const { events, signals, strip, meta } = this.rollout.push(obj);
    if (this.shells.push(obj) && !this.firstRead) this.publishBackground();
    for (const event of events) this.sink.chat(MAIN_THREAD, event, live);
    this.linkChildren();
    if (strip !== undefined) this.sink.strip(strip);
    if (meta !== undefined) this.sink.meta(meta);
    if (live) {
      for (const signal of signals) this.sink.signal(signal);
      return;
    }
    if (!this.firstRead) return;
    for (const signal of signals) {
      if (TURN_SIGNALS.has(signal.kind))
        this.replayedTurn = { kind: signal.kind, at: lineTime(obj) };
    }
  }

  /**
   * Codex writes a turn's start as it creates its rollout, which the daemon finds a moment later:
   * replayed, that start was never forwarded, and the session showed as not working all through
   * its first turn. A first read that ends inside a turn started since the session did now starts
   * it; an older one, as in a rollout resumed after Codex was killed mid-turn, does not. A file
   * rewritten later is replayed without signals, as before.
   */
  private caughtUp(): void {
    const turn = this.replayedTurn;
    const since = this.since === undefined ? Number.NaN : Date.parse(this.since);
    if (this.firstRead && turn?.kind === "turn_start" && turn.at >= since) {
      this.sink.signal({ kind: "turn_start" });
    }
    if (this.firstRead) this.publishBackground();
    this.firstRead = false;
    this.replayedTurn = undefined;
  }
}

/**
 * Follows Codex's `session_index.jsonl`, where Codex appends a line each time it names a
 * conversation (on its own at the start, and on a rename). The names already there settle into
 * the last one before it is told; each one appended later is told as it comes.
 */
function namesTailer(rolloutPath: string, sink: SourceSink): JsonlTailer | undefined {
  const index = sessionIndexFor(rolloutPath);
  if (index === undefined) return undefined;
  const tailer = new JsonlTailer(index.indexPath, { pollMs: sink.pollMs });
  let caughtUp = false;
  let latest: string | undefined;
  tailer.on("line", (obj) => {
    const name = threadNameOf(obj, index.threadId);
    if (name === undefined) return;
    if (caughtUp) sink.title(name);
    else latest = name;
  });
  tailer.on("caughtUp", () => {
    if (caughtUp) return;
    caughtUp = true;
    if (latest !== undefined) sink.title(latest);
  });
  tailer.on("error", (err) => sink.error(err));
  return tailer;
}

/** Sub-agent rollouts are looked for this many times less often than a file is read. */
const CHILD_POLL_FACTOR = 4;

/** A rollout line's time in ms, NaN without one. */
function lineTime(obj: unknown): number {
  const at = (obj as { timestamp?: unknown } | null)?.timestamp;
  return typeof at === "string" ? Date.parse(at) : Number.NaN;
}

/** The signals that open or close a turn. */
const TURN_SIGNALS = new Set<AgentSignal["kind"]>(["turn_start", "turn_end", "turn_abort"]);
