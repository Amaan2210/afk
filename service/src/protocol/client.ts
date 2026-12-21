import { z } from "zod";
import { DaemonSettingsSchema, SessionKindSchema } from "./shared.js";

const id = z.string();
const sessionId = z.string();

export const AuthSchema = z.object({
  type: z.literal("auth"),
  token: z.string(),
  protocol: z.number(),
  client: z.object({ kind: z.enum(["android", "cli"]), name: z.string() }),
});

export const SessionCreateSchema = z.object({
  type: z.literal("session.create"),
  id,
  cwd: z.string(),
  kind: SessionKindSchema,
  args: z.array(z.string()),
  name: z.string().optional(),
  prompt: z.string().optional(),
});

export const SessionKillSchema = z.object({ type: z.literal("session.kill"), id, sessionId });
export const SessionResumeSchema = z.object({ type: z.literal("session.resume"), id, sessionId });
export const SessionRenameSchema = z.object({
  type: z.literal("session.rename"),
  id,
  sessionId,
  name: z.string(),
});

export const PtySubscribeSchema = z.object({
  type: z.literal("pty.subscribe"),
  id,
  sessionId,
  cols: z.number().int(),
  rows: z.number().int(),
});
export const PtyUnsubscribeSchema = z.object({ type: z.literal("pty.unsubscribe"), sessionId });
export const PtyInputSchema = z.object({
  type: z.literal("pty.input"),
  sessionId,
  data: z.string(),
});
export const PtyResizeSchema = z.object({
  type: z.literal("pty.resize"),
  sessionId,
  cols: z.number().int(),
  rows: z.number().int(),
});

/** The most events one snapshot or page may ask for. */
export const MAX_CHAT_PAGE = 1000;
const chatLimit = z.number().int().min(1).max(MAX_CHAT_PAGE);

/** With `limit`, the snapshot holds only the thread's latest `limit` events. */
export const ChatSubscribeSchema = z.object({
  type: z.literal("chat.subscribe"),
  id,
  sessionId,
  threadId: z.string().optional(),
  limit: chatLimit.optional(),
});
/** The `limit` events before position `before` of a thread's history; answered with `chat.page`. */
export const ChatOlderSchema = z.object({
  type: z.literal("chat.older"),
  id,
  sessionId,
  threadId: z.string().optional(),
  before: z.number().int().min(0),
  limit: chatLimit,
});
export const ChatUnsubscribeSchema = z.object({
  type: z.literal("chat.unsubscribe"),
  sessionId,
  threadId: z.string().optional(),
});

export const PendingAnswerSchema = z.object({
  type: z.literal("pending.answer"),
  id,
  sessionId,
  pendingId: z.string(),
  choiceIndices: z.array(z.number().int()).optional(),
  text: z.string().optional(),
  decision: z.enum(["allow", "allow_always", "deny"]).optional(),
  /** One answer per question, for a question with `more`: its first, then each of `more`. */
  answers: z
    .array(
      z.object({
        choiceIndices: z.array(z.number().int()).optional(),
        text: z.string().optional(),
      }),
    )
    .optional(),
});

/** The slash commands the session's agent offers, for suggestions; answered with `commands`. */
export const CommandsListSchema = z.object({
  type: z.literal("commands.list"),
  id,
  sessionId,
});

/** The most file bytes one `upload.chunk` carries, so its frame stays under the 1 MiB limit. */
export const UPLOAD_CHUNK_BYTES = 512 * 1024;

/**
 * Starts sending a file from the phone into the session's uploads folder; answered with
 * `upload.ready`, which names the upload and the path the file will have.
 */
export const UploadBeginSchema = z.object({
  type: z.literal("upload.begin"),
  id,
  sessionId,
  name: z.string().min(1).max(255),
  size: z.number().int().nonnegative(),
});

/**
 * The next piece of an upload, from `offset`, as base64; answered with `upload.received`. The piece
 * that reaches the announced size completes the file.
 */
export const UploadChunkSchema = z.object({
  type: z.literal("upload.chunk"),
  id,
  uploadId: z.string(),
  offset: z.number().int().nonnegative(),
  data: z.string().max(Math.ceil(UPLOAD_CHUNK_BYTES / 3) * 4),
});

/** Drops an unfinished upload and what it wrote. No reply. */
export const UploadCancelSchema = z.object({
  type: z.literal("upload.cancel"),
  uploadId: z.string(),
});

export const FsListDirsSchema = z.object({
  type: z.literal("fs.listDirs"),
  id,
  path: z.string().optional(),
});

export const DaemonSettingsGetSchema = z.object({ type: z.literal("daemon.settings.get"), id });
export const DaemonSettingsSetSchema = z.object({
  type: z.literal("daemon.settings.set"),
  id,
  settings: DaemonSettingsSchema.partial(),
});

/**
 * Unpairs the phone, ends every session and stops the daemon. Accepted from the CLI and from the
 * paired phone (its Unpair).
 */
export const DaemonStopSchema = z.object({ type: z.literal("daemon.stop"), id });

// device.* are accepted only on the local (CLI) token; the daemon enforces that, not the schema.
export const DeviceAddSchema = z.object({ type: z.literal("device.add"), id, name: z.string() });
export const DeviceListSchema = z.object({ type: z.literal("device.list"), id });
export const DeviceRemoveSchema = z.object({
  type: z.literal("device.remove"),
  id,
  deviceId: z.string(),
});

export const ClientMessageSchema = z.discriminatedUnion("type", [
  AuthSchema,
  SessionCreateSchema,
  SessionKillSchema,
  SessionResumeSchema,
  SessionRenameSchema,
  PtySubscribeSchema,
  PtyUnsubscribeSchema,
  PtyInputSchema,
  PtyResizeSchema,
  ChatSubscribeSchema,
  ChatUnsubscribeSchema,
  ChatOlderSchema,
  PendingAnswerSchema,
  CommandsListSchema,
  UploadBeginSchema,
  UploadChunkSchema,
  UploadCancelSchema,
  FsListDirsSchema,
  DaemonSettingsGetSchema,
  DaemonSettingsSetSchema,
  DaemonStopSchema,
  DeviceAddSchema,
  DeviceListSchema,
  DeviceRemoveSchema,
]);
export type ClientMessage = z.infer<typeof ClientMessageSchema>;

const clientTypes: ReadonlySet<string> = new Set(
  ClientMessageSchema.options.map((o) => o.shape.type.value),
);

/** True when `type` names a client-to-daemon message. */
export function isClientType(type: string): boolean {
  return clientTypes.has(type);
}
