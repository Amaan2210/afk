import { MAIN_THREAD } from "../agents/hub-session.js";
import { listCommands } from "../commands.js";
import { notFound } from "./errors.js";
import { chatSnapshotFrame } from "./frames.js";
import type { HandlerMap } from "./handlers.js";

export const chatHandlers: Pick<
  HandlerMap,
  "chat.subscribe" | "chat.unsubscribe" | "chat.older" | "commands.list"
> = {
  /**
   * The thread's history (only its latest `limit` events, when given), then its live events; the
   * session's latest strip, if any, follows.
   */
  "chat.subscribe"(conn, msg, { deps }) {
    const { sessionId, limit } = msg;
    const threadId = msg.threadId ?? MAIN_THREAD;
    if (deps.registry.get(sessionId) === undefined) throw notFound(`no session ${sessionId}`);
    const snapshot = chatSnapshotFrame(deps.hub, sessionId, threadId, limit);
    const strip = deps.hub.latestStrip(sessionId);
    conn.subscribeChat(sessionId, threadId, limit);
    conn.ack(msg.id);
    conn.send(snapshot);
    if (strip !== undefined) conn.send({ type: "strip.update", sessionId, strip });
  },

  "chat.unsubscribe"(conn, msg) {
    conn.unsubscribeChat(msg.sessionId, msg.threadId ?? MAIN_THREAD);
  },

  /** Events the snapshot left out, as the phone scrolls back to them. */
  "chat.older"(conn, msg, { deps }) {
    const { sessionId, before, limit } = msg;
    const threadId = msg.threadId ?? MAIN_THREAD;
    if (deps.registry.get(sessionId) === undefined) throw notFound(`no session ${sessionId}`);
    const { events, start } = deps.hub.page(sessionId, threadId, limit, before);
    conn.send({ type: "chat.page", id: msg.id, sessionId, threadId, events, start });
  },

  /** Read from disk on each ask, so a command added meanwhile shows up. */
  async "commands.list"(conn, msg, { deps }) {
    const record = deps.registry.get(msg.sessionId);
    if (record === undefined) throw notFound(`no session ${msg.sessionId}`);
    const { kind, cwd } = record.session;
    conn.send({ type: "commands", id: msg.id, commands: await listCommands(kind, cwd) });
  },
};
