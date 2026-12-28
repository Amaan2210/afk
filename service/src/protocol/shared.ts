import { z } from "zod";

export const PROTOCOL_VERSION = 1;
export const DEFAULT_PORT = 2350;

export const SessionKindSchema = z.enum(["shell", "claude", "codex"]);
export type SessionKind = z.infer<typeof SessionKindSchema>;

export const SessionStateSchema = z.enum(["idle", "working", "needs_input", "finished", "ended"]);
export type SessionState = z.infer<typeof SessionStateSchema>;

export const ErrorCodeSchema = z.enum([
  "unauthorized",
  "protocol_mismatch",
  "bad_request",
  "not_found",
  "session_ended",
  "pending_changed",
  "internal",
]);
export type ErrorCode = z.infer<typeof ErrorCodeSchema>;

/** One question of a prompt: what is asked and how it can be answered. */
export const QuestionItemSchema = z.object({
  /** A short title for it, such as the tab Claude shows over several questions. */
  header: z.string().optional(),
  text: z.string(),
  multiSelect: z.boolean(),
  allowsText: z.boolean(),
  options: z.array(
    z.object({
      label: z.string(),
      description: z.string().optional(),
      recommended: z.boolean().optional(),
    }),
  ),
});
export type QuestionItem = z.infer<typeof QuestionItemSchema>;

export const PendingSchema = z.discriminatedUnion("kind", [
  QuestionItemSchema.extend({
    kind: z.literal("question"),
    id: z.string(),
    /** The questions after this first one, when the agent asks several at once. */
    more: z.array(QuestionItemSchema).optional(),
  }),
  z.object({
    kind: z.literal("permission"),
    id: z.string(),
    tool: z.string(),
    summary: z.string(),
    /** Why the agent asks, in its own words (Codex says why it needs more access). */
    detail: z.string().optional(),
  }),
]);
export type Pending = z.infer<typeof PendingSchema>;

/** A shell or agent the session's agent left running in the background. */
export const BackgroundTaskSchema = z.object({
  id: z.string(),
  kind: z.enum(["shell", "agent"]),
  /** The agent's description of it, else the command. */
  label: z.string(),
  startedAt: z.string(),
});
export type BackgroundTask = z.infer<typeof BackgroundTaskSchema>;

export const SessionSchema = z.object({
  id: z.string(),
  name: z.string(),
  cwd: z.string(),
  kind: SessionKindSchema,
  state: SessionStateSchema,
  createdAt: z.string(),
  lastActivityAt: z.string(),
  endedAt: z.string().optional(),
  exitCode: z.number().optional(),
  gitBranch: z.string().optional(),
  agentSessionId: z.string().optional(),
  lastMessage: z.string().optional(),
  /** Present, and true, while the agent runs without asking permission. */
  skipsPermissions: z.boolean().optional(),
  subagentsRunning: z.number(),
  pending: PendingSchema.optional(),
  /** What runs in the background, oldest first; absent when nothing does. Claude only. */
  background: z.array(BackgroundTaskSchema).optional(),
});
export type Session = z.infer<typeof SessionSchema>;

export const ChatEventSchema = z.object({
  id: z.string(),
  threadId: z.string(),
  at: z.string(),
  kind: z.enum(["user", "assistant", "tool", "subagent", "question", "permission", "turn"]),
  text: z.string().optional(),
  tool: z
    .object({
      name: z.string(),
      summary: z.string(),
      status: z.enum(["running", "ok", "error"]),
      input: z.string().optional(),
      result: z.string().optional(),
    })
    .optional(),
  subagent: z
    .object({
      threadId: z.string(),
      name: z.string(),
      task: z.string(),
      status: z.enum(["running", "done", "error"]),
      toolUses: z.number(),
    })
    .optional(),
  pending: PendingSchema.optional(),
  turn: z.object({ phase: z.enum(["start", "end"]) }).optional(),
  /** What a slash command the user ran printed (a `user` event's), plain text. */
  output: z.string().optional(),
  /** A `user` event another Claude session sent, not the user: that session's name. */
  from: z.string().optional(),
  /** The event belongs to a branch the user replaced (a message cancelled and sent again). */
  dropped: z.boolean().optional(),
});
export type ChatEvent = z.infer<typeof ChatEventSchema>;

export const StripSchema = z.object({
  at: z.string(),
  model: z.object({ id: z.string(), name: z.string() }).optional(),
  thinking: z.string().optional(),
  contextUsedPct: z.number().optional(),
  /** Tokens in the context now (the latest request's input side). */
  contextUsedTokens: z.number().optional(),
  contextSize: z.number().optional(),
  costUsd: z.number().optional(),
  durationMs: z.number().optional(),
  fiveHourPct: z.number().optional(),
  sevenDayPct: z.number().optional(),
  tokensIn: z.number().optional(),
  tokensOut: z.number().optional(),
});
export type Strip = z.infer<typeof StripSchema>;

/** A slash command an agent offers, without its slash. */
export const SlashCommandSchema = z.object({
  name: z.string(),
  description: z.string().optional(),
});
export type SlashCommand = z.infer<typeof SlashCommandSchema>;

export const BatterySchema = z.object({
  percent: z.number(),
  /** On mains power. */
  pluggedIn: z.boolean(),
  charging: z.boolean(),
});
export type Battery = z.infer<typeof BatterySchema>;

export const StatsSchema = z.object({
  at: z.string(),
  ramUsedBytes: z.number(),
  ramTotalBytes: z.number(),
  cpuPercent: z.number(),
  keepAwakeActive: z.boolean(),
  /** Absent when the laptop has no battery or it cannot be read. */
  battery: BatterySchema.optional(),
});
export type Stats = z.infer<typeof StatsSchema>;

export const DaemonSettingsSchema = z.object({
  keepAwake: z.boolean(),
  keepAwakeGraceMin: z.number(),
  retentionHours: z.number(),
  /** What the phone calls this laptop; absent, it is the computer's own name. */
  laptopName: z.string().max(40).optional(),
});
export type DaemonSettings = z.infer<typeof DaemonSettingsSchema>;
