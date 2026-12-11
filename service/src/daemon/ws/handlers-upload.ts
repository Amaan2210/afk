import path from "node:path";
import { uploadsDir } from "../paths.js";
import { badRequest, notFound } from "./errors.js";
import type { HandlerMap } from "./handlers.js";

export const uploadHandlers: Pick<HandlerMap, "upload.begin" | "upload.chunk" | "upload.cancel"> = {
  /** Into the session's uploads folder, which Claude is started with leave to read. */
  async "upload.begin"(conn, msg, { deps, uploads }) {
    const record = deps.registry.get(msg.sessionId);
    if (record === undefined) throw notFound(`no session ${msg.sessionId}`);
    if (record.session.state === "ended") throw badRequest("the session has ended");
    const dir = uploadsDir(path.join(deps.paths.sessionsDir, msg.sessionId));
    const { uploadId, path: file } = await uploads.begin(dir, msg.name, msg.size);
    conn.send({ type: "upload.ready", id: msg.id, uploadId, path: file });
  },

  async "upload.chunk"(conn, msg, { uploads }) {
    const data = Buffer.from(msg.data, "base64");
    const { received } = await uploads.chunk(msg.uploadId, msg.offset, data);
    conn.send({ type: "upload.received", id: msg.id, uploadId: msg.uploadId, received });
  },

  async "upload.cancel"(_conn, msg, { uploads }) {
    await uploads.cancel(msg.uploadId);
  },
};
