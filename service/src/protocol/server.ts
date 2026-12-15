import { z } from "zod";
import {
  ChatEventSchema,
  DaemonSettingsSchema,
  ErrorCodeSchema,
  PendingSchema,
  SessionSchema,
  SlashCommandSchema,
  StatsSchema,
  StripSchema,
} from "./shared.js";

const sessionId = z.string();

export const HelloSchema = z.object({
  type: z.literal("hello"),
  protocol: z.number(),
  daemon: z.object({
    version: z.string(),
    hostname: z.string(),
    platform: z.string(),
    tailscaleIp: z.string().optional(),
  }),
  device: z.object({ id: z.string(), name: z.string() }),
});

// Result fields (sessionId, deviceId, token, devices) ride along via passthrough.
export const AckSchema = z.object({ type: z.literal("ack"), id: z.string() }).passthrough();

export const ErrorSchema = z.object({
  type: z.literal("error"),
  id: z.string().optional(),
  code: ErrorCodeSchema,
  message: z.string(),
});

export const SessionsSnapshotSchema = z.object({
  type: z.literal("sessions.snapshot"),
  sessions: z.array(SessionSchema),
});
export const SessionUpdatedSchema = z.object({
  type: z.literal("session.updated"),
  session: SessionSchema,
});
export const SessionRemovedSchema = z.object({ type: z.literal("session.removed"), sessionId });

export const StatsMessageSchema = StatsSchema.extend({ type: z.literal("stats") });

export const DaemonSettingsMessageSchema = z.object({
  type: z.literal("daemon.settings"),
  id: z.string().optional(),
  settings: DaemonSettingsSchema,
});

export const PtySnapshotSchema = z.object({
  type: z.literal("pty.snapshot"),
  sessionId,
  cols: z.number().int(),
  rows: z.number().int(),
  data: z.string(),
});
export const PtyDataSchema = z.object({ type: z.literal("pty.data"), sessionId, data: z.string() });
export const PtyResizedSchema = z.object({
  type: z.literal("pty.resized"),
  sessionId,
  cols: z.number().int(),
  rows: z.number().int(),
});

/** `start`: the position of the first event in the thread's history; older ones are left out. */
export const ChatSnapshotSchema = z.object({
  type: z.literal("chat.snapshot"),
  sessionId,
  threadId: z.string(),
  events: z.array(ChatEventSchema),
  start: z.number().int().min(0).optional(),
});
/** `index`: the event's position in the thread's history. */
export const ChatEventMessageSchema = z.object({
  type: z.literal("chat.event"),
  sessionId,
  threadId: z.string(),
  event: ChatEventSchema,
  index: z.number().int().min(0).optional(),
});
/** The answer to `chat.older`: older events, the first at position `start`. */
export const ChatPageSchema = z.object({
  type: z.literal("chat.page"),
  id: z.string(),
  sessionId,
  threadId: z.string(),
  events: z.array(ChatEventSchema),
  start: z.number().int().min(0),
});

export const StripUpdateSchema = z.object({
  type: z.literal("strip.update"),
  sessionId,
  strip: StripSchema,
});

export const NotifySchema = z.object({
  type: z.literal("notify"),
  event: z.enum(["needs_input", "finished", "subagent_finished"]),
  sessionId,
  sessionName: z.string(),
  title: z.string(),
  body: z.string(),
  pending: PendingSchema.optional(),
});

export const FsDirsSchema = z.object({
  type: z.literal("fs.dirs"),
  id: z.string(),
  path: z.string().optional(),
  parent: z.string().optional(),
  dirs: z.array(z.object({ name: z.string(), path: z.string() })),
  recent: z.array(z.string()),
});

export const CommandsSchema = z.object({
  type: z.literal("commands"),
  id: z.string(),
  commands: z.array(SlashCommandSchema),
});

/** An upload has begun: its id, and the laptop path the file has once complete. */
export const UploadReadySchema = z.object({
  type: z.literal("upload.ready"),
  id: z.string(),
  uploadId: z.string(),
  path: z.string(),
});

/** The bytes of an upload written so far; all of them once the file is complete. */
export const UploadReceivedSchema = z.object({
  type: z.literal("upload.received"),
  id: z.string(),
  uploadId: z.string(),
  received: z.number().int().nonnegative(),
});

export const ServerMessageSchema = z.discriminatedUnion("type", [
  HelloSchema,
  AckSchema,
  ErrorSchema,
  SessionsSnapshotSchema,
  SessionUpdatedSchema,
  SessionRemovedSchema,
  StatsMessageSchema,
  DaemonSettingsMessageSchema,
  PtySnapshotSchema,
  PtyDataSchema,
  PtyResizedSchema,
  ChatSnapshotSchema,
  ChatEventMessageSchema,
  ChatPageSchema,
  StripUpdateSchema,
  NotifySchema,
  FsDirsSchema,
  CommandsSchema,
  UploadReadySchema,
  UploadReceivedSchema,
]);
export type ServerMessage = z.infer<typeof ServerMessageSchema>;
