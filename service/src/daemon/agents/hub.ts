import { EventEmitter } from "node:events";
import type { BackgroundTask, ChatEvent, Pending, Strip } from "../../protocol/index.js";
import type { SessionRegistry } from "../sessions/registry.js";
import { CLAUDE_BYPASS_MODE } from "../sessions/permissions.js";
import type { AgentSignal } from "../sessions/state.js";
import type { RolloutMeta } from "./codex/rollout.js";
import { HubSession, MAIN_THREAD, type AttachedSource, type ThreadPage } from "./hub-session.js";
import { ClaudeSource, CodexSource, type SourceSink } from "./hub-sources.js";
import { truncate } from "./summarize.js";

const DEFAULT_POLL_MS = 250;
/** How many times slower the files are polled while no phone is connected to show the chat. */
const UNWATCHED_SLOWDOWN = 8;
const DEFAULT_EXIT_GRACE_MS = 5000;
/**
 * How long after an Esc key the hub looks whether it cancelled a Claude turn: time for the
 * prompt's hook to arrive (Esc can follow Enter at once) and for Claude to write its lines.
 */
const DEFAULT_ESCAPE_CHECK_MS = 1500;
/** Longest `lastMessage` taken from a transcript, the ellipsis included. */
const LAST_MESSAGE_MAX = 200;

type TurnKind = "turn_start" | "turn_end";

export interface ChatHubOptions {
  /** How often transcripts and sub-agent folders are polled. */
  pollMs?: number;
  /** How long a session's files are still read after its process exits. */
  exitGraceMs?: number;
  /** How long after an Esc key a Claude turn with no reply yet is taken as cancelled. */
  escapeCheckMs?: number;
  /** An I/O failure reading one of a session's files; ignored by default. */
  onError?: (sessionId: string, err: Error) => void;
  now?: () => Date;
}

export interface ChatMessage {
  sessionId: string;
  threadId: string;
  event: ChatEvent;
  /** The event's position in the thread's history. */
  index: number;
}

export interface ChatHubEvents {
  /** An event to show, new or replacing the earlier one with the same id (an upsert). */
  chat: [message: ChatMessage];
  strip: [update: { sessionId: string; strip: Strip }];
  /** A thread's history was cleared and is about to be read again: re-fetch it with `history`. */
  reset: [thread: { sessionId: string; threadId: string }];
}

/**
 * Each session's chat: what its agent's transcript (Claude) or rollout (Codex) says, read into
 * per-thread histories, plus turn and pending markers made from the session's signals. Lines
 * already in a file when it is attached become history only; lines appended later also signal
 * the session (a question opening or closing, a Codex turn starting or ending).
 *
 * The hub keeps state only for sessions the registry has, stops reading a session's files a
 * grace period after its process exits, and drops its state when the session is removed.
 */
export class ChatHub extends EventEmitter<ChatHubEvents> {
  private readonly sessions = new Map<string, HubSession>();
  private readonly pollMs: number;
  private watched = true;
  private readonly exitGraceMs: number;
  private readonly escapeCheckMs: number;
  private readonly onError: (sessionId: string, err: Error) => void;
  private readonly now: () => Date;

  constructor(
    private readonly registry: SessionRegistry,
    opts: ChatHubOptions = {},
  ) {
    super();
    this.pollMs = opts.pollMs ?? DEFAULT_POLL_MS;
    this.exitGraceMs = opts.exitGraceMs ?? DEFAULT_EXIT_GRACE_MS;
    this.escapeCheckMs = opts.escapeCheckMs ?? DEFAULT_ESCAPE_CHECK_MS;
    this.onError = opts.onError ?? (() => undefined);
    this.now = opts.now ?? (() => new Date());
    registry.on("signal", (sessionId, signal) => this.onSignal(sessionId, signal));
    registry.on("exit", (sessionId) => this.onExit(sessionId));
    registry.on("removed", (sessionId) => this.remove(sessionId));
    registry.on("escape", (sessionId) => this.onEscape(sessionId));
  }

  /** Reads a Claude transcript into the main thread and its sub-agents' files into theirs. */
  attachClaude(sessionId: string, transcriptPath: string): void {
    const since = this.registry.get(sessionId)?.session.createdAt;
    this.attach(sessionId, transcriptPath, (sink) => new ClaudeSource(transcriptPath, sink, since));
  }

  attachCodex(sessionId: string, rolloutPath: string): void {
    const since = this.registry.get(sessionId)?.session.createdAt;
    this.attach(sessionId, rolloutPath, (sink) => new CodexSource(rolloutPath, sink, since));
  }

  /**
   * Whether a phone is connected. Without one nobody reads the chat, so the files are polled
   * less often; they are still read, because their lines also drive each session's state. When
   * a phone connects, every file is read at once, so the chat it gets is current.
   */
  setWatched(watched: boolean): void {
    if (this.watched === watched) return;
    this.watched = watched;
    if (watched) for (const session of this.sessions.values()) session.attached?.flush();
  }

  /** Stops reading the session's files; its history stays. */
  detach(sessionId: string): void {
    this.sessions.get(sessionId)?.detach();
  }

  /**
   * Reads what the session's files hold now instead of at the next poll. Call it before applying
   * a hook's signal, so the lines the agent wrote before the hook ran come first.
   */
  flush(sessionId: string): void {
    this.sessions.get(sessionId)?.attached?.flush();
  }

  history(sessionId: string, threadId: string): ChatEvent[] {
    return this.sessions.get(sessionId)?.history(threadId) ?? [];
  }

  /** The `limit` events before position `before` (the end when not given); see HubSession. */
  page(sessionId: string, threadId: string, limit: number, before?: number): ThreadPage {
    return this.sessions.get(sessionId)?.page(threadId, limit, before) ?? { events: [], start: 0 };
  }

  threads(sessionId: string): string[] {
    return this.sessions.get(sessionId)?.threads() ?? [];
  }

  latestStrip(sessionId: string): Strip | undefined {
    return this.sessions.get(sessionId)?.strip;
  }

  updateStrip(sessionId: string, strip: Strip): void {
    const session = this.session(sessionId);
    if (session === undefined) return;
    session.strip = strip;
    this.emit("strip", { sessionId, strip });
  }

  private attach(
    sessionId: string,
    path: string,
    create: (sink: SourceSink) => AttachedSource,
  ): void {
    const session = this.session(sessionId);
    if (session === undefined) return;
    const cleared = session.attach(create(this.sinkFor(sessionId, session)), path);
    for (const threadId of cleared) this.emit("reset", { sessionId, threadId });
  }

  /** The hub's state for a session the registry has, created on first use. */
  private session(sessionId: string): HubSession | undefined {
    let session = this.sessions.get(sessionId);
    if (session === undefined && this.registry.get(sessionId) !== undefined) {
      session = new HubSession();
      this.sessions.set(sessionId, session);
    }
    return session;
  }

  /**
   * Esc cancels a Claude turn. Once a reply has begun, Claude writes "[Request interrupted by
   * user]" and that line ends the turn. Before any reply, Claude puts the prompt back into its
   * input and writes nothing, and no hook runs: a turn still working with no reply a moment after
   * an Esc was cancelled. An Esc that only closed a menu before the first reply is taken as a
   * cancel too; the Stop hook still finishes the turn.
   */
  private onEscape(sessionId: string): void {
    const session = this.sessions.get(sessionId);
    if (session === undefined || this.registry.get(sessionId)?.session.kind !== "claude") return;
    clearTimeout(session.escapeTimer);
    session.escapeTimer = setTimeout(() => {
      session.escapeTimer = undefined;
      // Read what Claude wrote meanwhile: an interrupt line or a reply settles it.
      session.attached?.flush();
      const state = this.registry.get(sessionId)?.session.state;
      if (state === "working" && session.awaitingReply) {
        this.registry.signal(sessionId, { kind: "turn_abort" });
      }
    }, this.escapeCheckMs).unref();
  }

  /** The agent may still be flushing its last lines: keep reading a little, then stop. */
  private onExit(sessionId: string): void {
    const session = this.sessions.get(sessionId);
    if (session?.attached !== undefined) session.detachAfter(this.exitGraceMs);
  }

  private remove(sessionId: string): void {
    this.sessions.get(sessionId)?.detach();
    this.sessions.delete(sessionId);
  }

  private sinkFor(sessionId: string, session: HubSession): SourceSink {
    return {
      pollMs: () => (this.watched ? this.pollMs : this.pollMs * UNWATCHED_SLOWDOWN),
      chat: (threadId, event, live) => {
        // An old branch going away says nothing about the turn under way.
        if (event.dropped === true) return this.show(sessionId, session, threadId, event);
        if (live && threadId === MAIN_THREAD && event.kind !== "user" && event.kind !== "turn") {
          session.awaitingReply = false;
        }
        this.show(sessionId, session, threadId, event);
        if (live && threadId === MAIN_THREAD && event.kind === "assistant" && event.text) {
          this.lateReply(sessionId, event.text);
        }
      },
      clear: (threadId) => {
        session.clear(threadId);
        this.emit("reset", { sessionId, threadId });
      },
      thread: (threadId) => session.addThread(threadId),
      signal: (signal) => {
        if (this.registry.get(sessionId) !== undefined) this.registry.signal(sessionId, signal);
      },
      strip: (strip) => this.updateStrip(sessionId, strip),
      meta: (meta) => this.codexMeta(sessionId, meta),
      permissionMode: (mode) => this.permissionMode(sessionId, mode),
      title: (title) => this.registry.adoptAgentTitle(sessionId, title),
      background: (tasks) => this.background(sessionId, tasks),
      error: (err) => this.onError(sessionId, err),
    };
  }

  private show(sessionId: string, session: HubSession, threadId: string, event: ChatEvent): void {
    const index = session.upsert(threadId, event);
    this.emit("chat", { sessionId, threadId, event, index });
  }

  /** A reply read after the turn ended (the Stop hook won the race) is still its last message. */
  private lateReply(sessionId: string, text: string): void {
    if (this.registry.get(sessionId)?.session.state !== "finished") return;
    this.registry.setMeta(sessionId, { lastMessage: lastMessageOf(text) });
  }

  /** Sends the session again only when the list changed. */
  private background(sessionId: string, tasks: BackgroundTask[]): void {
    const record = this.registry.get(sessionId);
    if (record === undefined || record.session.state === "ended") return;
    const before = record.session.background ?? [];
    if (JSON.stringify(before) === JSON.stringify(tasks)) return;
    this.registry.setMeta(sessionId, { background: tasks });
  }

  /** Sends the session again only when the mode moved into or out of bypassing permissions. */
  private permissionMode(sessionId: string, mode: string): void {
    const record = this.registry.get(sessionId);
    if (record === undefined) return;
    const skips = mode === CLAUDE_BYPASS_MODE;
    if ((record.session.skipsPermissions === true) === skips) return;
    this.registry.setMeta(sessionId, { skipsPermissions: skips });
  }

  /** The rollout's thread id names the Codex conversation unless something already has. */
  private codexMeta(sessionId: string, meta: RolloutMeta): void {
    const record = this.registry.get(sessionId);
    if (meta.threadId === undefined || record === undefined) return;
    if (record.session.agentSessionId !== undefined) return;
    this.registry.setMeta(sessionId, { agentSessionId: meta.threadId });
  }

  /**
   * Runs inside `registry.signal`, after the reducer and before "updated" and "notify", so it must
   * not read files: callers flush first.
   */
  private onSignal(sessionId: string, signal: AgentSignal): void {
    this.resolveDropped(sessionId);
    const hubSession = this.sessions.get(sessionId);
    if (hubSession !== undefined && signal.kind === "turn_start") hubSession.awaitingReply = true;
    switch (signal.kind) {
      case "turn_start":
      case "turn_end":
        return this.turn(sessionId, signal);
      case "pending":
        // A prompt the session did not take (Claude's late notice of one already shown, or a
        // permission reported while a question is open) gets no card of its own.
        if (this.registry.get(sessionId)?.session.pending?.id !== signal.pending.id) return;
        return this.pending(sessionId, signal.pending);
      case "pending_cleared":
        return this.pendingCleared(sessionId, signal.pendingId);
      // An aborted turn gets no marker: it did not finish, and the next prompt's start shows the
      // boundary.
      case "turn_abort":
      default:
        return;
    }
  }

  /**
   * The reducer drops a session's pending on more than `pending_cleared`: a newer pending, a turn
   * boundary, the process exiting. Whatever dropped it, its card is shown resolved.
   */
  private resolveDropped(sessionId: string): void {
    const session = this.sessions.get(sessionId);
    const id = session?.lastPendingId;
    if (session === undefined || id === undefined) return;
    if (this.registry.get(sessionId)?.session.pending?.id === id) return;
    session.lastPendingId = undefined;
    this.resolve(sessionId, session, id);
  }

  /**
   * Marks a turn boundary in the main thread; a bare turn_end takes the transcript's text. An end
   * is marked only when the reducer finished the session: one it ignored (sub-agents still
   * running) is no boundary.
   */
  private turn(sessionId: string, signal: Extract<AgentSignal, { kind: TurnKind }>): void {
    const session = this.session(sessionId);
    if (session === undefined) return;
    const phase = signal.kind === "turn_start" ? "start" : "end";
    const finished = this.registry.get(sessionId)?.session.state === "finished";
    const id = phase === "end" && !finished ? undefined : session.turnMarkerId(phase);
    if (id !== undefined) {
      const at = this.now().toISOString();
      this.show(sessionId, session, MAIN_THREAD, {
        id,
        threadId: MAIN_THREAD,
        at,
        kind: "turn",
        turn: { phase },
      });
    }
    const text = session.attached?.lastAssistantText;
    if (signal.kind === "turn_end" && signal.lastMessage === undefined && text !== undefined) {
      this.registry.setMeta(sessionId, { lastMessage: lastMessageOf(text) });
    }
  }

  /**
   * Shows a pending as a chat event with its id. When the transcript already showed that id (an
   * AskUserQuestion it read first), the pending is added to that event, which it already carries
   * unless the question was answered.
   */
  private pending(sessionId: string, pending: Pending): void {
    const session = this.session(sessionId);
    if (session === undefined) return;
    session.lastPendingId = pending.id;
    const shown = session.find(MAIN_THREAD, pending.id);
    if (shown?.pending !== undefined) return;
    const event: ChatEvent = shown
      ? { ...shown, pending }
      : {
          id: pending.id,
          threadId: MAIN_THREAD,
          at: this.now().toISOString(),
          kind: pending.kind,
          pending,
        };
    this.show(sessionId, session, MAIN_THREAD, event);
  }

  private pendingCleared(sessionId: string, pendingId?: string): void {
    const session = this.sessions.get(sessionId);
    const id = pendingId ?? session?.lastPendingId;
    if (session === undefined || id === undefined) return;
    if (id === session.lastPendingId) session.lastPendingId = undefined;
    this.resolve(sessionId, session, id);
  }

  /** Shows the event with this id without its `pending`, unless it is already shown so. */
  private resolve(sessionId: string, session: HubSession, id: string): void {
    const shown = session.find(MAIN_THREAD, id);
    if (shown?.pending === undefined) return;
    const resolved = { ...shown };
    delete resolved.pending;
    this.show(sessionId, session, MAIN_THREAD, resolved);
  }
}

/** `text` as a session's `lastMessage`: at most LAST_MESSAGE_MAX characters, ellipsis included. */
function lastMessageOf(text: string): string {
  return text.length > LAST_MESSAGE_MAX ? truncate(text, LAST_MESSAGE_MAX - 1) : text;
}
