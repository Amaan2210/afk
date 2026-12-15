import type { ChatEvent, Strip } from "../../protocol/index.js";

/** The thread of the session's own conversation; sub-agent threads are named after their files. */
export const MAIN_THREAD = "main";

export type TurnPhase = "start" | "end";

/** An agent log being read into a session's chat. */
export interface AttachedSource {
  /** Text of the main thread's latest assistant message. */
  readonly lastAssistantText: string | undefined;
  start(): void;
  stop(): void;
  /** Reads what the files hold now: the main one first, then the sub-agents'. */
  flush(): void;
}

/** Some of a thread's events, the oldest at position `start` of its whole history. */
export interface ThreadPage {
  events: ChatEvent[];
  start: number;
}

/** One thread's events in the order their ids first appeared, and where each id stands. */
class ThreadLog {
  readonly events: ChatEvent[] = [];
  readonly at = new Map<string, number>();

  /** Adds `event`, or replaces the one with its id in place; returns its position. */
  upsert(event: ChatEvent): number {
    const index = this.at.get(event.id);
    if (index !== undefined) {
      this.events[index] = event;
      return index;
    }
    this.at.set(event.id, this.events.length);
    this.events.push(event);
    return this.events.length - 1;
  }

  clear(): void {
    this.events.length = 0;
    this.at.clear();
  }
}

/**
 * One session's chat as the hub keeps it: each thread's events in the order their ids first
 * appeared, an event re-emitted with a known id replacing the old one in place; the latest status
 * strip; and the agent log attached to it, if any.
 */
export class HubSession {
  private readonly histories = new Map<string, ThreadLog>([[MAIN_THREAD, new ThreadLog()]]);
  private turns = 0;
  private lastPhase: TurnPhase | undefined;
  strip: Strip | undefined;
  /** Id of the last pending the session was given and the hub has not shown resolved yet. */
  lastPendingId: string | undefined;
  private source: AttachedSource | undefined;
  /** The file last attached, kept after detaching. */
  private path: string | undefined;
  private stopTimer: NodeJS.Timeout | undefined;
  /**
   * True from a turn's start until the main thread shows the agent's first reply to it (text, a
   * tool call, a question).
   */
  awaitingReply = false;
  /** The check an Esc key set off; see ChatHub. */
  escapeTimer: NodeJS.Timeout | undefined;

  /** `main`, then the sub-agent threads in the order they were discovered. */
  threads(): string[] {
    return [...this.histories.keys()];
  }

  history(threadId: string): ChatEvent[] {
    return [...(this.histories.get(threadId)?.events ?? [])];
  }

  /**
   * The `limit` events before position `before` (the end when not given), oldest first, and the
   * position of the first of them.
   */
  page(threadId: string, limit: number, before?: number): ThreadPage {
    const events = this.histories.get(threadId)?.events ?? [];
    const end = Math.min(before ?? events.length, events.length);
    const start = Math.max(0, end - limit);
    return { events: events.slice(start, end), start };
  }

  find(threadId: string, eventId: string): ChatEvent | undefined {
    const log = this.histories.get(threadId);
    const index = log?.at.get(eventId);
    return index === undefined ? undefined : log?.events[index];
  }

  addThread(threadId: string): void {
    if (!this.histories.has(threadId)) this.histories.set(threadId, new ThreadLog());
  }

  /** Adds or replaces `event`; returns its position in the thread's history. */
  upsert(threadId: string, event: ChatEvent): number {
    let log = this.histories.get(threadId);
    if (log === undefined) {
      log = new ThreadLog();
      this.histories.set(threadId, log);
    }
    return log.upsert(event);
  }

  /** Forgets a thread's events but keeps the thread: its file is about to be read again. */
  clear(threadId: string): void {
    this.histories.get(threadId)?.clear();
  }

  /**
   * The id of the next turn marker (`turn-1`, `turn-2`, …). Every start gets one (an interrupted
   * turn has no end, so two starts can follow each other); an end right after another end gets
   * none, as Codex reports a turn's end twice.
   */
  turnMarkerId(phase: TurnPhase): string | undefined {
    if (phase === "end" && this.lastPhase === "end") return undefined;
    this.lastPhase = phase;
    this.turns += 1;
    return `turn-${this.turns}`;
  }

  get attached(): AttachedSource | undefined {
    return this.source;
  }

  /**
   * Starts reading `source` from `path`, after stopping whatever was attached before. A file other
   * than the one last attached starts the chat afresh: its event ids may repeat the old file's.
   * Returns the threads whose history that cleared (none when the file is the same).
   */
  attach(source: AttachedSource, path: string): string[] {
    this.detach();
    let cleared: string[] = [];
    if (this.path !== undefined && this.path !== path) {
      cleared = this.threads();
      this.histories.clear();
      this.histories.set(MAIN_THREAD, new ThreadLog());
      this.strip = undefined;
    }
    this.path = path;
    this.source = source;
    source.start();
    return cleared;
  }

  /** Detaches after `ms` unless detached or attached again first. */
  detachAfter(ms: number): void {
    clearTimeout(this.stopTimer);
    this.stopTimer = setTimeout(() => this.detach(), ms).unref();
  }

  /** Stops reading; the history and strip stay. */
  detach(): void {
    clearTimeout(this.stopTimer);
    this.stopTimer = undefined;
    clearTimeout(this.escapeTimer);
    this.escapeTimer = undefined;
    this.source?.stop();
    this.source = undefined;
  }
}
