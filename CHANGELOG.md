# Changelog

All notable changes to this project are documented in this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- Chat shows a message another Claude session sent, as a card headed "From" and that session's
  name (`ChatEvent.from`).

### Fixed

- Esc in Chat did not put a stopped message back in a named Claude conversation: the name in
  the line above Claude's box hid the box from the app.
- Typing on the Terminal tab could jump to Chat: after a change of tab with the keyboard open,
  the keyboard stayed on Chat's box. It now moves to the tab's input.

## [1.1.0] - 2026-12-26

### Added

- Several questions asked at once get a card with a step per question and a "Check your answers"
  step that sends them all. Needs both the laptop and the app on this version (new `answers` in
  `pending.answer`).
- Codex: approval prompts reach the phone as a card with Codex's reason. AFK adds a hook when it
  starts Codex; the first time, Codex asks to trust it (press 2, then Enter).
- Codex: questions open a question card and wait for their answers.
- Codex: sub-agents show as threads in Chat, and commands left running and sub-agents show as
  background work. "Notify only when all done" is offered for Codex.
- Codex: renaming a conversation in Codex renames the session in AFK.
- Codex: unsent text moves between Chat and Codex's input box on a change of tab, and Esc on the
  Chat tab puts a stopped message back in the Chat box.

### Fixed

- A Chat message to Codex is sent; it stayed in Codex's input box.
- Esc before Codex replies removes the stopped message from Chat.
- The "finished" notification says the reply that just ended the turn, not the one before.
- Codex's own notes (plugins, skills, sub-agent notices) stay out of Chat.
- Esc on the Chat tab puts a stopped Claude message back in the Chat box also once Claude's
  reply has begun, while no reply text shows; Claude itself gives it back only before that.
- The phone reads the `afk pair` QR code more reliably: it has a wider light border, and the
  scanner also reads light-on-dark codes.

## [1.0.2] - 2026-12-18

### Added

- Chat shows what a slash command prints (`/context`, `/model`, `/compact` and others) in a grey
  box under the command, folded to 6 lines; a tap shows all. Commands Claude logs another way,
  such as `/status` and `/rename`, now show in Chat too. Needs both the laptop and the app on this
  version (new `output` on a chat event).
- Settings has one switch that turns all session notifications off. The three kinds keep their
  choices for when it is on again; the "AFK is connected" notice stays, as Android needs it.
- A new session joins a group by itself when every other session in its folder is in that group.
  A session you take out of a group stays out.
- When the folder picker cannot reach the laptop, it lists the folders of your sessions and the
  C:\ and D:\ drives instead of failing, and lists the laptop's folders once it connects.

### Changed

- Quitting Claude or Codex (`/exit`) leaves the session open at its PowerShell prompt, where
  `claude` or `codex` starts again. Typing `exit` there, closing the window or Kill ends it.
- A GitHub release's text is its version's section of this changelog, not a list of PR titles.

### Fixed

- Chat opens with the latest 100 events and fetches older ones as you scroll up, so a long thread
  opens in about a second instead of several. Needs both the laptop and the app on this version;
  with either one older, Chat loads the whole thread as before (new `chat.subscribe` `limit`,
  `chat.older` and `chat.page`).
- Chat shows "Loading chat…" with a spinner while a thread's history arrives, not a blank page.
- Links in Chat open in the browser when tapped: `[label](url)` and bare web addresses.
- The README no longer shows screenshots that were never added.
- Chat shows a message you send while Claude is working. Claude takes it into the running turn,
  and the laptop used to skip it, so only the terminal showed it.
- Once Claude has answered and waits for its background agents, Chat says "Waiting for 1
  background agent", not "Thinking…".
- Chat no longer shows "1 shell running" after Claude stops that shell itself. Shells Claude moves
  to the background when they take too long now show there too.

## [1.0.1] - 2026-12-14

### Added

- Chat shows what Claude runs in the background: "1 shell running · Run tests · 4m" over the
  Chat box. Tap it for the list; an agent opens its thread. The session card says it too
  ("Finished · 1 shell running"). The laptop reads it from Claude's transcript (new
  `Session.background`).
- "Notify only when all done", per session, in its ⋯ menu and on a long press in the list:
  no notice when a sub-agent ends, and none when Claude stops while a shell or agent still runs.
  Questions and permissions still notify.
- Esc on the Chat tab puts a message Claude has not answered back in the Chat box.

### Fixed

- Chat no longer jumps to the start of a long last message while you type below it.
- A group's ⋯ menu sits at the right edge of its heading.
- The Chat box has the same gap before the send button as after the paperclip, and less space
  above the Esc row.

## [1.0.0] - 2026-12-11

The first stable release. The app and the laptop service have been in daily use for weeks.

### Added

- Send files from the phone: 📎 next to the Chat box picks photos or any file (up to 50 MB each),
  which upload to the session's folder on the laptop; each one's path goes into your message for
  Claude or Codex to read (new `upload.begin`, `upload.chunk`, `upload.cancel` messages).
- Permission cards name the tool and show what it would run (a command, file or URL), from
  Claude's `PermissionRequest` hook, as soon as Claude asks.
- Inline code in Chat is teal.
- A new app icon.
- Groups for sessions, made on the phone: long-press a session, Move to a group. The list shows
  each group under its heading, which folds; a group's ⋯ menu renames, moves or deletes it.
- The list's filters are one row of drop-downs: Group, Status and Type.
- Each session opens on the tab it was last left on, Terminal or Chat.
- Esc, Tab, arrows and Enter under the Chat box, as on the Terminal tab.
- Pasted text in Chat shows in a folded "Pasted text" box, without Claude's `<pasted_content>`
  tags.
- A notice on the sessions list when a newer release is out, checked once when the app opens.
- "Run in the background" in Settings, and an Allow button on the Reconnecting banner, while
  Android limits AFK's battery use.

### Fixed

- The laptop's battery never showed: the app dropped it from the stats message.
- A long command no longer stretches its permission card; it scrolls inside it.
- A message cancelled with Esc before Claude answered, then sent again, no longer shows twice in
  Chat (`ChatEvent.dropped`).
- Opening the app reconnects at once instead of waiting out the retry delay.

## [0.2.0] - 2026-12-09

### Added

- Chat suggests slash commands while you type one: the agent's built-ins, your own and the
  project's commands and skills, and enabled plugins (new `commands.list` request).
- Runs of tool calls in Chat fold into one row that opens to list them.
- A line under the chat says what the agent is doing while it works.
- The laptop's battery (percent, plugged in or not) next to RAM in the top strip.
- A "Ctx tokens" strip chip with the tokens in the context, on by default (`contextUsedTokens`).
- A session takes its name from Claude's `/rename`, unless you named it in AFK.

### Fixed

- The Chat box keeps its draft when you leave a session and come back.
- A blank gap under the Chat box when it took focus.
- An idle Claude or Codex card said "Shell · idle".
- Codex's context percent counted the whole session, not what is in the context now.

## [0.1.0] - 2026-12-07

The first release: the service (daemon and CLI) and the Android app.

### Added

- Daemon that owns Claude Code, Codex and shell sessions as PowerShell pseudo-terminals (node-pty
  and ConPTY), with a session state machine (`idle`, `working`, `needs_input`, `finished`,
  `ended`), unique live session names, a 24-hour retention window for ended sessions, and a
  headless terminal per session so a late client gets the current screen.
- Per-session injection of hooks and a status line (Claude Code) and a notify program (Codex)
  that report to the daemon over loopback, without touching the user's own settings; the user's
  own Codex `notify` program still runs after each turn.
- Chat view data for both agents, read from Claude Code transcripts (sub-agents included) and
  Codex rollouts, with a status strip and answers to questions and permission prompts.
- Authenticated WebSocket API and loopback HTTP relays, specified in `protocol/` with a JSON
  Schema generated from the daemon's zod schemas and checked in CI.
- Binding to the Tailscale address and loopback; the daemon waits up to 30 seconds for Tailscale
  at start and picks its address up later if it appears.
- Keep-awake while a session works, device pairing with a QR code, system stats, and a folder
  picker backend.
- CLI `afk`: `daemon`, `claude`, `codex`, `shell`, `attach`, `ls`, `kill`, `pair`, `devices`,
  `unpair` and `service start|stop|status`. Nothing runs at logon: AFK starts in the background
  with the first session or `afk pair`, and stops on `afk unpair` or once the last session has
  ended with no phone paired.
- Every session has a window on the laptop, also one started or resumed from the phone, and ends
  when its last window closes or its agent quits.
- README, architecture notes, and a release workflow that publishes the `@amaan063/afk` package to npm
  with provenance on a `v*` tag.
- Android app (`android/`): pairs with the daemon by QR code over Tailscale and shows the session
  list with filters and search, a live terminal (vendored Termux emulator with a key bar and pinch
  zoom), a chat view where questions and permission prompts are answered in place, a sub-agent
  thread screen, new sessions with a folder picker and launch flags, settings (laptop, themes and
  modes, status strip, notifications, terminal), an offline banner and an About screen with the
  bundled licences.
- In the app: typing goes straight into the terminal, a session can be muted or hidden from the
  phone, the laptop named, and the chat renders markdown (headings, lists, quotes, tables).
  Ended sessions leave the list. Disconnect this phone stops the phone's connection and
  notifications while every agent keeps running; Unpair ends every session and stops AFK on
  the laptop.
- Keep laptop awake is off by default, and Codex sessions start without Codex's status line.
- `android/install-on-phone.ps1` builds the release APK and installs it over USB in one step.
- A foreground service on the phone keeps the connection alive, starts on boot when paired, and
  posts notifications for questions, finished turns and sub-agents with up to three actions.
- CI for the app on JDK 21, a phone QA checklist, and an `android` release job that attaches
  `afk-<tag>.apk` to the GitHub release, signed with a keystore from secrets when present.

### Known limitations

- Windows-only daemon; the CLI and tests also run on Linux in CI.
- Restarting the daemon ends every session and clears the list; ended sessions are kept in memory for 24 hours only while it runs.
- Free-text answers to multi-select questions are refused.
- Codex approval prompts are not detected; the session shows as working and the phone gets no
  card for them. Answer them in the terminal view.
- The user's own Codex `notify` must name a program, not a `.cmd` or `.bat` script.
- A few Claude prompt keystrokes are unverified from the phone.
- Resuming a session whose command carried a prompt passes that prompt to the agent again.
- Only sessions started through `afk` are listed.
- A second window at a different size can redraw imperfectly until the session next paints.
- Node.js 24.15.0 crashes intermittently in the test suite (a libuv bug); develop on 22.23.x or
  24.22 and newer.
- Android app limitations are listed in `docs/android-follow-ups.md` and in the QA checklist's
  Known limitations.

[Unreleased]: https://github.com/Amaan2210/afk/compare/v1.1.0...HEAD
[1.1.0]: https://github.com/Amaan2210/afk/compare/v1.0.2...v1.1.0
[1.0.2]: https://github.com/Amaan2210/afk/compare/v1.0.1...v1.0.2
[1.0.1]: https://github.com/Amaan2210/afk/compare/v1.0.0...v1.0.1
[1.0.0]: https://github.com/Amaan2210/afk/compare/v0.2.0...v1.0.0
[0.2.0]: https://github.com/Amaan2210/afk/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/Amaan2210/afk/releases/tag/v0.1.0
