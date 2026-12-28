# AFK protocol v1

The contract between the laptop daemon (`afk daemon`) and its clients: the Android app and the `afk` CLI. The daemon's zod schemas in `service/src/protocol/` are the executable form of this document; `protocol/afk-protocol.schema.json` is generated from them, and `protocol/examples/*.json` are sample messages both sides validate against in tests.

## Transport

- **WebSocket** at `ws://<host>:<port>/ws`. Default port **2350** ("AFK" on a phone keypad). The daemon binds its Tailscale IPv4 and loopback; never `0.0.0.0` unless configured.
- **HTTP (loopback only)** at `http://127.0.0.1:<port>` for hook and status-line relays and `/health`.
- Text frames carry one JSON object each. Every object has a string `type`. Byte payloads (terminal I/O) are base64 strings in the `data` field.
- Requests that need a reply carry a client-chosen `id` (string). The daemon answers with `ack` or `error` carrying the same `id`. Events pushed by the daemon have no `id`.

## Handshake

1. Client connects and sends, as its first frame:
   ```json
   {
     "type": "auth",
     "token": "<device token>",
     "protocol": 1,
     "client": { "kind": "android", "name": "Pixel 8" }
   }
   ```
   `client.kind` is `android` or `cli`.
2. Daemon replies `hello`, then `sessions.snapshot`, then `stats`, then `daemon.settings`.
   ```json
   {
     "type": "hello",
     "protocol": 1,
     "daemon": {
       "version": "0.1.0",
       "hostname": "MY-LAPTOP",
       "platform": "win32",
       "tailscaleIp": "100.84.12.9"
     },
     "device": { "id": "dev_8f3a", "name": "Pixel 8" }
   }
   ```
3. Any frame before a successful `auth`, a bad token, or a protocol mismatch closes the socket with an `error` (`unauthorized` / `protocol_mismatch`).

Device tokens come from `afk pair`, which shows a QR code holding this JSON (no whitespace):

```json
{ "afk": 1, "host": "100.84.12.9", "port": 2350, "token": "<device token>" }
```

`afk` is the payload's format version. `host` is the daemon's Tailscale IPv4 address (in 100.64.0.0/10), the one `hello` reports as `tailscaleIp`; `afk pair` refuses while the daemon has none. `port` is the daemon's port and `token` the new device's token, shown only this once. The CLI uses a local token stored in the daemon config, readable only by the user.

## Shared types

```ts
type SessionKind = "shell" | "claude" | "codex";
type SessionState = "idle" | "working" | "needs_input" | "finished" | "ended";

interface Session {
  id: string; // "s_" + 12 base32 chars
  name: string; // defaults to the folder name
  cwd: string;
  kind: SessionKind; // agent currently or most recently running
  state: SessionState;
  createdAt: string; // ISO 8601
  lastActivityAt: string;
  endedAt?: string;
  exitCode?: number;
  gitBranch?: string;
  agentSessionId?: string; // Claude session id or Codex thread id
  lastMessage?: string; // ≤ 200 chars, for cards and notifications
  skipsPermissions?: true; // the agent asks no permission: from its launch flags, then Claude's mode at each prompt
  subagentsRunning: number;
  pending?: Pending; // present only while state is "needs_input"
  background?: BackgroundTask[]; // Claude only; absent when nothing runs in the background
}

// A shell or agent Claude started in the background (Bash or Agent with run_in_background).
// It runs from the tool's result until Claude Code's <task-notification> for it; all of them
// end when Claude exits. Tasks launched before the session was created are left out.
type BackgroundTask = {
  id: string; // Claude's task id; an agent's is its agentId
  kind: "shell" | "agent";
  label: string; // the call's description, else the command; ≤ 80 chars
  startedAt: string;
};

interface QuestionItem {
  header?: string; // a short title, such as the tab Claude shows over several questions
  text: string;
  multiSelect: boolean;
  allowsText: boolean;
  options: { label: string; description?: string; recommended?: boolean }[];
}

type Pending =
  | (QuestionItem & {
      kind: "question";
      id: string;
      more?: QuestionItem[]; // the questions after this first one, when several are asked at once
    })
  | {
      kind: "permission";
      id: string;
      tool: string;
      summary: string;
      detail?: string; // why the agent asks, in its own words (Codex)
    };

interface ChatEvent {
  id: string; // stable per transcript line
  threadId: string; // "main" or a sub-agent thread id
  at: string; // ISO 8601
  kind:
    | "user"
    | "assistant"
    | "tool"
    | "subagent"
    | "question"
    | "permission"
    | "turn";
  text?: string; // user, assistant (markdown subset)
  tool?: {
    name: string;
    summary: string;
    status: "running" | "ok" | "error";
    input?: string;
    result?: string;
  };
  subagent?: {
    threadId: string;
    name: string;
    task: string;
    status: "running" | "done" | "error";
    toolUses: number;
  };
  pending?: Pending; // question, permission
  from?: string; // on a user event another Claude session sent: that session's name
  dropped?: boolean; // on a branch the user replaced: clients hide it
  turn?: { phase: "start" | "end" };
}

interface Strip {
  at: string;
  model?: { id: string; name: string };
  thinking?: string;
  contextUsedPct?: number; // 0–100
  contextUsedTokens?: number; // tokens in the context now
  contextSize?: number; // tokens
  costUsd?: number;
  durationMs?: number;
  fiveHourPct?: number;
  sevenDayPct?: number;
  tokensIn?: number;
  tokensOut?: number;
}

interface Stats {
  at: string;
  ramUsedBytes: number;
  ramTotalBytes: number;
  cpuPercent: number; // 0–100
  keepAwakeActive: boolean;
  battery?: { percent: number; pluggedIn: boolean; charging: boolean }; // absent: none or unknown; read once a minute
}

interface DaemonSettings {
  keepAwake: boolean; // default false
  keepAwakeGraceMin: number; // default 10
  retentionHours: number; // default 24
  laptopName?: string; // what `hello` gives as `hostname`; absent = the computer's own name
}
```

## Client → daemon

| `type`                               | Fields                                                                                                                     | Reply                                                                                                                                                                                           |
| ------------------------------------ | -------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `auth`                               | `token`, `protocol`, `client{kind,name}`                                                                                   | `hello` …                                                                                                                                                                                       |
| `session.create`                     | `id`, `cwd`, `kind`, `args: string[]`, `name?`, `prompt?`                                                                  | `ack{sessionId}`                                                                                                                                                                                |
| `session.kill`                       | `id`, `sessionId`                                                                                                          | `ack`. A session that has already ended is removed from the list                                                                                                                                |
| `session.resume`                     | `id`, `sessionId` (an ended session with `agentSessionId`)                                                                 | `ack{sessionId}` of the new session                                                                                                                                                             |
| `session.rename`                     | `id`, `sessionId`, `name`                                                                                                  | `ack`                                                                                                                                                                                           |
| `pty.subscribe`                      | `id`, `sessionId`, `cols`, `rows`                                                                                          | `ack`, then `pty.snapshot`, then `pty.data` stream                                                                                                                                              |
| `pty.unsubscribe`                    | `sessionId`                                                                                                                | —                                                                                                                                                                                               |
| `pty.input`                          | `sessionId`, `data` (base64)                                                                                               | —                                                                                                                                                                                               |
| `pty.resize`                         | `sessionId`, `cols`, `rows`                                                                                                | —                                                                                                                                                                                               |
| `chat.subscribe`                     | `id`, `sessionId`, `threadId?` (default `"main"`), `limit?` (1 to 1000: the snapshot holds only the latest `limit` events) | `ack`, then `chat.snapshot`, then `chat.event` stream                                                                                                                                           |
| `chat.unsubscribe`                   | `sessionId`, `threadId?`                                                                                                   | —                                                                                                                                                                                               |
| `chat.older`                         | `id`, `sessionId`, `threadId?`, `before` (a position), `limit` (1 to 1000)                                                 | `chat.page`: the `limit` events before position `before`                                                                                                                                        |
| `pending.answer`                     | `id`, `sessionId`, `pendingId`, `choiceIndices?: number[]`, `text?`, `decision?: "allow"\|"allow_always"\|"deny"`, `answers?: { choiceIndices?, text? }[]` | `ack`                                                                                                                                                                                           |
| `commands.list`                      | `id`, `sessionId`                                                                                                          | `commands`                                                                                                                                                                                      |
| `upload.begin`                       | `id`, `sessionId`, `name`, `size` (bytes, at most 50 MB)                                                                   | `upload.ready`                                                                                                                                                                                  |
| `upload.chunk`                       | `id`, `uploadId`, `offset`, `data` (base64, at most 512 KiB of file)                                                       | `upload.received`                                                                                                                                                                               |
| `upload.cancel`                      | `uploadId`                                                                                                                 | —                                                                                                                                                                                               |
| `fs.listDirs`                        | `id`, `path?` (absent = drives / roots)                                                                                    | `fs.dirs`                                                                                                                                                                                       |
| `daemon.settings.get`                | `id`                                                                                                                       | `daemon.settings`                                                                                                                                                                               |
| `daemon.settings.set`                | `id`, `settings: Partial<DaemonSettings>`                                                                                  | `daemon.settings`                                                                                                                                                                               |
| `daemon.stop`                        | `id`                                                                                                                       | `ack`, then the daemon unpairs the phone, ends every session and stops. From the CLI, or from the paired phone (its Unpair); a phone that did not ask is closed with `unauthorized`             |
| `device.add` _(local token only)_    | `id`, `name`                                                                                                               | `ack{deviceId, token}` — the token is returned once, never stored in clear. One phone is paired at a time: the new one replaces any paired before, whose sockets are closed with `unauthorized` |
| `device.list` _(local token only)_   | `id`                                                                                                                       | `ack{devices: {id,name,createdAt,lastSeenAt?}[]}`                                                                                                                                               |
| `device.remove` _(local token only)_ | `id`, `deviceId`                                                                                                           | `ack`                                                                                                                                                                                           |

`session.create` semantics: the daemon spawns the shell in `cwd`, then types the launch line. For `claude`: `claude <args…> [prompt]`; for `codex`: `codex <args…> [prompt]`; for `shell`: nothing (`args` and `prompt` must be empty). `prompt` is passed as the agent's positional first prompt, quoted. `cwd` must be an absolute path to a folder on a local drive: a relative path, or a network or device path (one starting with `\`, or `//`), is a `bad_request`, and so is a folder that does not exist; any other failure to read it is `internal`. `fs.listDirs` refuses the same paths.

`commands.list` lists the slash commands the session's agent offers, for suggestions while typing: for Claude its built-ins, the user's and the project's commands (`commands/**/*.md`, folders joined with `:`) and skills (`skills/*/SKILL.md`), and those of plugins installed for every project or for the session's folder and not turned off in `enabledPlugins` (named `plugin:command`); for Codex its built-ins and `~/.codex/prompts/*.md` as `prompts:<name>`; for a shell nothing. Read from disk on each request.

Uploads send a file from the phone to the session's `uploads` folder, inside its own folder under the config folder (so it goes when the session leaves the list), in order: each `upload.chunk` starts at the previous one's end and waits for its `upload.received`; the one that reaches `size` completes the file, written until then as `<name>.part`. The name loses any folders and characters Windows refuses, and a name already taken gets a number (`photo (2).jpg`). An upload with no chunk for 2 minutes is dropped. Claude is started with leave to read the folder (`permissions.additionalDirectories` in its `--settings` file).

Session names (`session.create` `name`, `session.rename` `name`) are trimmed and capped at 64 characters; a name with a control character is a `bad_request`. A blank name on `session.create` means the folder's name; on `session.rename` it is a `bad_request`. Names are unique among live sessions, so the name a session ends up with can differ from the one asked for: one another live session holds gets the first free `-2`, `-3`, … suffix. The `ack` of `session.create` and `session.rename` does not carry the name; the final one arrives in the `session.updated` for that session (sent before the `ack`).

`pending.answer` semantics: the daemon translates the answer into the keystrokes the agent's prompt expects, then clears `pending` when the agent confirms (hook or transcript) or after the next output. `text` without `choiceIndices` means a free-text answer typed into the composer. A question with `more` takes `answers` instead, one per question (the first, then each of `more`), all typed in one go. Some answers are typed in several chunks with a short pause between them; if the session's `pending` changes (or clears) during a pause, the daemon types nothing more and replies `pending_changed`: part of the answer may have reached the prompt, so the client should show the session's current state rather than retry.

## Daemon → client

| `type`              | Fields                                                                                                           |
| ------------------- | ---------------------------------------------------------------------------------------------------------------- |
| `hello`             | `protocol`, `daemon{version,hostname,platform,tailscaleIp?}`, `device{id,name}`                                  |
| `ack`               | `id`, plus any result fields named above                                                                         |
| `error`             | `id?`, `code`, `message`                                                                                         |
| `sessions.snapshot` | `sessions: Session[]`                                                                                            |
| `session.updated`   | `session: Session`                                                                                               |
| `session.removed`   | `sessionId`                                                                                                      |
| `stats`             | `Stats` fields (every 5 s while any client is connected)                                                         |
| `daemon.settings`   | `id?`, `settings: DaemonSettings`                                                                                |
| `pty.snapshot`      | `sessionId`, `cols`, `rows`, `data` (base64 of serialized screen + scrollback)                                   |
| `pty.data`          | `sessionId`, `data` (base64)                                                                                     |
| `pty.resized`       | `sessionId`, `cols`, `rows`                                                                                      |
| `chat.snapshot`     | `sessionId`, `threadId`, `events: ChatEvent[]`, `start?` (position of the first event; older ones left out)      |
| `chat.event`        | `sessionId`, `threadId`, `event: ChatEvent`, `index?` (the event's position in the thread)                       |
| `chat.page`         | `id`, `sessionId`, `threadId`, `events: ChatEvent[]`, `start` (position of the first event)                      |
| `strip.update`      | `sessionId`, `strip: Strip`                                                                                      |
| `notify`            | `event: "needs_input"\|"finished"\|"subagent_finished"`, `sessionId`, `sessionName`, `title`, `body`, `pending?` |
| `commands`          | `id`, `commands: {name, description?}[]` (no slash; sorted by name)                                              |
| `upload.ready`      | `id`, `uploadId`, `path` (where the file will be on the laptop)                                                  |
| `upload.received`   | `id`, `uploadId`, `received` (bytes written so far)                                                              |
| `fs.dirs`           | `id`, `path?`, `parent?`, `dirs: {name,path}[]`, `recent: string[]`                                              |

Error codes: `unauthorized`, `protocol_mismatch`, `bad_request`, `not_found`, `session_ended`, `pending_changed`, `internal`.

## Loopback HTTP (relays)

All bodies are JSON; all responses are `200 {}` on success, except `/statusline`, which answers `200 {"hideOriginal": boolean}`: true while a phone shows the session's terminal, and the relay then does not draw the user's own status line. Relays must exit 0 even if the daemon is unreachable, so an agent's hook never fails because of AFK.

| Route                            | Header                        | Body                                                                                                                                                                                                    |
| -------------------------------- | ----------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `POST /hooks/claude/:event`      | `X-AFK-Session: <session id>` | the hook's stdin JSON, verbatim. `:event` ∈ `SessionStart`, `UserPromptSubmit`, `PreToolUse`, `PostToolUse`, `Notification`, `PermissionRequest`, `Stop`, `SubagentStart`, `SubagentStop`, `SessionEnd` |
| `POST /hooks/codex`              | `X-AFK-Session`               | the Codex `notify` JSON argument, verbatim. `afk hook codex-notify` then runs the user's own `notify` program from `$CODEX_HOME/config.toml` (default `~/.codex`), if any, with the same argument       |
| `POST /hooks/dropped`            | `X-AFK-Session`               | `{"event":"Stop","reason":"…"}` — sent by `afk hook` instead of a payload it could not relay (not valid JSON, or cut off); the daemon logs it at debug level, which `afk daemon --verbose` shows        |
| `POST /statusline`               | `X-AFK-Session`               | the status-line stdin JSON, verbatim                                                                                                                                                                    |
| `POST /sessions/:id/agent-start` | —                             | `{"kind":"claude"\|"codex","pid":n}` — sent by `afk exec` just before it spawns the real agent                                                                                                          |
| `POST /sessions/:id/agent-exit`  | —                             | `{"code":n}` — sent by `afk exec` when the agent exits; the session returns to `idle` and keeps `kind`                                                                                                  |
| `GET /health`                    | —                             | → `{"ok":true,"version":"…","uptimeSec":n}`                                                                                                                                                             |

`ChatEvent` delivery is an **upsert by `id`**: a tool event is sent once as `running` and again, with the same `id`, when its result arrives. Clients replace the earlier event in place. An event sent again with `dropped: true` (and only its `id`, `threadId`, `at` and `kind`) belongs to a branch the user replaced, as when a message is cancelled with Esc before Claude answers and then sent again; clients hide it.

`afk hook` reads its stdin until the stream ends, giving up 300 ms after the last byte or 1 s after it started, and posts with a 0.7 s timeout, so a hook never holds the agent for more than about 2 s.

A `turn` event marks a turn boundary in the main thread. Every turn start gets one. A turn end gets one only when it finished the session, so not one reported while sub-agents still run, and not a second one in a row. An interrupted turn has no end marker: the next start follows the last one.

## Versioning

`protocol` is an integer. Additive changes (new optional fields, new message types a client may ignore) keep the number. Anything else bumps it, and `hello`/`auth` mismatch is an error.
