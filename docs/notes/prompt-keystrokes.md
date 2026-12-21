# Agent prompt keystrokes: verification notes

Checked on 2026-10-31 against the real agents through the real ConPTY (`nodePtyFactory`, 120x40,
`TERM=xterm-256color`), for Task 14 of the service plan (`keystrokesForAnswer`, `chunksForAnswer`).

|             | Version                                                  |
| ----------- | -------------------------------------------------------- |
| Windows     | 11 (10.0.26200)                                          |
| Claude Code | 2.1.316 (`C:\Users\user\.local\bin\claude.exe`)         |
| Codex CLI   | 0.166.0 (`C:\Users\user\AppData\Roaming\npm\codex.cmd`) |

## Method

A throwaway driver (outside the repo) spawned `claude` in a scratch folder with `CLAUDECODE` and the
other `CLAUDE_CODE_*` variables removed (Claude refuses to start nested), waited for a prompt to
render, wrote candidate keys to the PTY and read the rendered result. The user's global setting is
`defaultMode: auto`, so permission probes passed `--permission-mode default`.

## Claude Code 2.1.316

| Prompt                                                                                                              | Keys                                   | Observed                                                                                                                                                                                                                            | Status               |
| ------------------------------------------------------------------------------------------------------------------- | -------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------- |
| AskUserQuestion, single-select (options render as `1. Cats`, `2. Dogs`, `3. Type something.`, `4. Chat about this`) | `2`                                    | Answered "Dogs" immediately. The digit alone selects and submits. A following `\r` is NOT needed and would land on the composer.                                                                                                    | verified             |
| same                                                                                                                | `Use ferrets\r` (text straight away)   | Answered "Cats": the text is ignored and Enter confirms option 1. Free text cannot be typed directly.                                                                                                                               | verified             |
| same, free text                                                                                                     | `3`, pause, `Use ferrets`, pause, `\r` | Answered "Use ferrets". The digit one past the last option focuses "Type something".                                                                                                                                                | verified             |
| same                                                                                                                | `3Use ferrets\r` in ONE write          | Answered "Cats": the text is dropped when the digit and text arrive together. The digit must be its own write, with a re-render before the text.                                                                                    | verified             |
| AskUserQuestion, multi-select (`1. [ ] Cats`, `2. [ ] Dogs`, `3. [ ] Birds`, `4. [ ] Type something`, `Submit`)     | `13`                                   | No change on screen: digits do NOT toggle here.                                                                                                                                                                                     | verified             |
| same                                                                                                                | Space                                  | Toggles the focused row (`[✔]`).                                                                                                                                                                                                    | verified             |
| same                                                                                                                | Down Down Space (one write)            | Moved two rows and toggled Birds. Cursor keys and Space coalesce fine.                                                                                                                                                              | verified             |
| same                                                                                                                | Down Down, then Enter on `Submit`      | Opens a review screen: "Review your answers ... Ready to submit your answers? `1 Submit answers` / `2. Cancel`".                                                                                                                    | verified             |
| same, review screen                                                                                                 | Enter (default `1 Submit answers`)     | not run                                                                                                                                                                                                                             | UNVERIFIED           |
| Bash permission (`rmdir afk_probe_dir`), `--permission-mode default`                                                | `1`                                    | Ran at once, no Enter needed.                                                                                                                                                                                                       | verified             |
| same                                                                                                                | `2`                                    | Not pressed. The label is "Yes, and always allow access to ... from this project".                                                                                                                                                  | UNVERIFIED (assumed) |
| same                                                                                                                | `3` / `4`                              | Not pressed. With this user's config the prompt had four rows: `1 Yes`, `2 Yes, and always allow ...`, `3 Yes, and switch to auto mode`, `4 No`. "No" is `3` only when the auto-mode row is absent, and `3` here would switch mode. | verified (layout)    |
| same                                                                                                                | Esc                                    | The prompt footer says "Esc to cancel". Not pressed.                                                                                                                                                                                | UNVERIFIED (assumed) |

Decisions that follow from this:

- Single-select is the digit with no Enter.
- Free text is two chunks: the digit of the row after the last option, then `text + "\r"`.
  The caller must wait for a re-render between chunks.
- Multi-select is Down/Space navigation, Enter on the Submit row, then (second chunk) Enter on the
  review screen (that last Enter is unverified).
- Permission: `1` allow, `2` allow always, and deny is Esc rather than `3`, because the row number
  of "No" depends on whether the switch-to-auto-mode row is shown, and pressing `3` there would
  silently change the permission mode.
- Digits address 1-9 only, so a single-select pick or the free-text row beyond the ninth option is
  rejected with `bad_request:`.

## Codex CLI 0.166.0

Superseded by the 2026-12-21 re-probe below. UNVERIFIED. Launching `codex -a on-request -s read-only "<prompt>"` in the PTY showed only the
login/welcome animation (no authenticated session on this machine), so no approval prompt appeared.
(`-a untrusted` is not accepted by this version; it takes `on-request` or `never`.) The table keeps:

- permission: `y` allow, `a` allow always, `n` deny (the TUI's documented approval keys);
- questions: same scheme as Claude.

Re-run the probe once Codex is signed in. The probe also started Codex's managed app-server
daemon (`codex.exe app-server --managed-daemon`), which outlives the TUI and had to be stopped by
hand.

## Re-probe, 2026-12-21: Claude Code 2.1.353 and Codex CLI 0.179.0

Same method (`node-pty` + `@xterm/headless`, 120x40), in a scratch folder. Codex approvals,
hooks and the input-box probes ran with a scratch `CODEX_HOME`; the first input probes ran with
the normal one and left a few short conversations in its history. A scratch `CODEX_HOME` must sit
outside the system temp folder: Codex refuses one there, and its socket path gets too long.

### Claude Code 2.1.353, AskUserQuestion with several questions

The prompt shows a tab row, `Ask  Color   Size   Pets   Submit`; an answered tab gets `✔`.

| Keys | Observed | Status |
| --- | --- | --- |
| digit on a single-select tab | Picks the option and moves to the next tab; nothing is sent yet. | verified |
| digit of the "Type something else" row, pause, text, Enter | Answers that tab with the text and moves on. | verified |
| Down/Space on a multi-select tab | As before; its last row is `Next` (more tabs follow) and Enter on it moves on. | verified |
| Enter on the Submit tab (review screen, `1. Submit answers` highlighted) | Sends every answer. | verified |
| digits while Claude's own input box holds text | Go into the input box, not the question ("Send or clear your message to answer"). | verified |

One question alone: a digit still answers and sends at once. A single multi-select question now
sends straight from its `Submit` row; there is no review screen any more.

### Codex CLI 0.179.0

| Prompt | Keys | Observed | Status |
| --- | --- | --- | --- |
| input box | text, then Enter 20-200 ms later | Enter dropped or taken as a new line: Codex on Windows reads fast keys as a paste. A long text failed even at 500 ms. | verified |
| input box | text inside bracketed paste (`ESC[200~` ... `ESC[201~`), Enter 50 ms later | Sent. | verified |
| approval (`-a on-request -s read-only`): `1. Yes, proceed (y)`, `2. Yes, and don't ask again ... (p)`, `3. No, and tell Codex what to do differently (esc)` | `y` | Ran the command. | verified |
| same | Esc | Cancelled; the turn ended "Conversation interrupted". | verified |
| same | `p` | Not pressed; the label names the key. | UNVERIFIED (label) |
| `request_user_input_async` (queued: "? 1 question · shift+← to answer") | Shift+← (`ESC[1;2D`) | Opens the first question: `1 of 2`, options, then `Other`. | verified |
| same, open | digit | Answers that question at once and shows the next one. | verified |
| same, open | Enter | Answers with the highlighted option. | verified |

Codex writes nothing to its rollout while an approval waits. Its `PermissionRequest` hook (Codex
hooks are stable in 0.179) fires as the prompt opens, with `tool_name` and `tool_input.command`
and `description`, much as Claude's does. Codex runs a hook only once it is trusted: a hook given
with `-c hooks.PermissionRequest=[...]` shows "Hooks need review" once, and "Trust all" is kept in
`config.toml` under `[hooks.state]`, by the hook's place and a hash of its command, so a stable
command is trusted once for good.

Each answer to a `request_user_input_async` question arrives in the rollout as a user message
`<send_user_message_question_reply>[{"answer","question","questionItemId":"[tool, call_id, index]"}]`.

Codex runs hook commands through PowerShell. A command that starts with a quoted path fails
("hook exited with code 1"); it must start with `& `, as in `& "C:\...\node.exe" "cli.js" hook
codex-permission`. The hook inherits the session's environment (`AFK_SESSION_ID`).

### Codex input box (0.179, 60 columns)

A rule, `› ` and the text, two spaces before each later row, a rule. A row holds the screen's
width minus 3 (Claude: minus 4). Codex wraps at spaces and drops the space; a word wider than a
row is cut. The empty box shows a dimmed `Ask Codex to do anything` with the cursor at column 2.
In a short terminal the box shows only the last row of a long text. A large paste shows as
`[Pasted Content N chars]`.

Esc before Codex replies prints "Conversation interrupted" and does not put the message back in
the box (Claude does): the text is gone from the terminal.

### Codex background work

A command still running when its tool call returns leaves a result chunk with `session_id` and no
`exit_code`; a later chunk with `exit_code`, or `item_completed` (`CommandExecution`, same
`process_id`), ends it. A sub-agent is a rollout of its own whose `session_meta` names
`source.subagent.thread_spawn.parent_thread_id`, `agent_path` and `agent_nickname`; the parent's
`spawn_agent` output `{"task_name": "/root/planning"}` matches `agent_path`.

## Known limitation (v1)

Free text on a multi-select question is rejected with `bad_request:` ("free text on a multi-select
question is not supported yet; use the terminal view"). Digits do nothing in multi-select, so the
single-select recipe (digit, then text) would send the text nowhere and Enter would act on row 1.
A variant that moves Down to the "Type something" row and types there has not been probed; the
Task 19 manual check may try it.

Free text is also rejected when empty or whitespace-only, or when it contains a control character
(U+0000-U+001F, U+007F), since those would be typed into the prompt as keys.
