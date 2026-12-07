# AFK

AFK lets you stay in control of your coding agents while away from your desk. A Node and
TypeScript daemon and CLI (`@amaan063/afk`, command `afk`) runs on your Windows laptop and owns your
Claude Code and Codex terminal sessions, and a native Android app connects to it over Tailscale so
you can watch, answer and steer those sessions from your phone.

**Status: the service and the Android app are both built; the app is tested by hand with the
checklist in [docs/qa-checklist-android.md](docs/qa-checklist-android.md).** Some behaviours
still need a check by a person on a real terminal or phone; they are listed under
[Pending user verification](docs/notes/attach-verification.md#pending-user-verification).

## How it works

The daemon owns every terminal. Your laptop window and your phone are both clients of it, which is
how the phone shows exactly what the laptop shows. Every session has a window on the laptop, and
ends when that window closes.

```
 Laptop (Windows 11)                                   Phone (Android)
 ┌───────────────────────────────────────────┐         ┌──────────────────────────┐
 │  afk daemon                               │  WS     │  AFK app                 │
 │   ├ Session registry + state machine      │◄───────►│   ├ Foreground service   │
 │   ├ PTY per session (node-pty / ConPTY)   │ Tailscale│   │   (socket, notifs)   │
 │   ├ Ring buffer of output per session     │         │   ├ Sessions / Session   │
 │   ├ Transcript watchers (Claude, Codex)   │         │   │   Terminal │ Chat     │
 │   ├ Hook + statusline receivers (HTTP)    │         │   ├ New session          │
 │   ├ System stats, keep-awake              │         │   └ Settings             │
 │   └ WebSocket API (token auth)            │         └──────────────────────────┘
 └───────▲──────────────▲────────────────────┘
         │ WS loopback  │ HTTP loopback
   afk claude …    hooks / statusline relay
   (attach client) (child processes of the agent)
```

A session is a real PowerShell (`pwsh` if present, else Windows PowerShell 5.1) in a folder. For
`afk claude`, the daemon types the agent's launch line into that shell, and the session ends
when that agent quits. Each session's agent is started with its
own hooks and status line (Claude Code) or notify program (Codex) pointing back at the daemon over
loopback; your own `~/.claude/settings.json` and `~/.codex/config.toml` are never changed. If
your `config.toml` sets a `notify` program, AFK still runs it after each Codex turn, with the
same argument Codex would have given it. The
daemon listens only on your Tailscale address and `127.0.0.1`. More in
[docs/architecture.md](docs/architecture.md).

## Install

1. Install [Tailscale](https://tailscale.com/download) on the laptop and on the phone, and sign in
   to the same tailnet.
2. Install Node.js 22 or newer (22.23 or later, or 24.22 or later; avoid 24.15.0, which has a
   known crash), then the CLI:

   ```
   npm i -g @amaan063/afk
   ```

3. Install the app: on the phone, download `afk-vX.Y.Z.apk` from the latest
   [GitHub Release](https://github.com/Amaan2210/afk/releases) and open it. When Android asks,
   allow your browser (or file manager) to install unknown apps, then install.
4. Pair the phone: run `afk pair` on the laptop and scan the QR code it prints in the AFK app.

Nothing runs at logon. AFK starts in the background, with no window, when you start your first
session or run `afk pair`. It stops when you run `afk unpair`, or by itself once the last session
has ended and no phone is paired. After a laptop restart, run `afk pair` again.

## Usage

Start agents from a terminal in the folder you want to work in:

```
afk claude --dangerously-skip-permissions
afk codex
afk shell
```

`afk claude`, `afk codex` and `afk shell` create a session in the current folder and attach this
window to it. Every session has a window on the laptop: one started from the phone opens its own.
A session ends when you close its window, when its agent quits, or when you end it from the phone
or with `afk kill`. `afk claude` and `afk codex` pass every argument after their own options to the
agent untouched; `--name` and `--port` count only before the first agent argument.

| Command                                           | What it does                                                                                                                                                                           |
| ------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `afk claude [--name n] [--port n] [claude args…]` | Start Claude Code in a new session in this folder and attach to it. The session is named after the folder unless `--name` is given.                                                    |
| `afk codex [--name n] [--port n] [codex args…]`   | The same for Codex.                                                                                                                                                                    |
| `afk shell [--name n] [--port n]`                 | A plain shell session; takes no arguments. Agents typed into it (`claude`, `codex`) are tracked too.                                                                                   |
| `afk attach <id\|name> [--port n]`                | Show a running session in this window too. A session ends when its last laptop window closes. A name matches running sessions only; an id matches any.                                 |
| `afk ls [--port n]`                               | List the sessions the daemon owns.                                                                                                                                                     |
| `afk kill [id\|name] [--port n]`                  | End a session. Inside a session, `afk kill` alone ends that session.                                                                                                                   |
| `afk pair [--name n] [--port n]`                  | Pair your phone, in place of any paired before. Starts AFK, waits for Tailscale if it is off, then prints a QR code and the host, port and token for the app. The token is shown once. |
| `afk devices [--port n]`                          | Show the paired phone.                                                                                                                                                                 |
| `afk unpair [--yes] [--port n]`                   | Unpair the phone, end every session and stop AFK. Says what will end and asks first; `--yes` skips the question.                                                                       |
| `afk service start\|stop\|status`                 | `start` starts AFK in the background by hand, `stop` is `afk unpair`, `status` prints whether it is running and what it is serving.                                                    |
| `afk daemon [--verbose] [--port n]`               | Run the daemon in this window instead of the background. Stopping it ends every session. `--port` is a development override and is not saved.                                          |

The service commands, one by one:

```
afk service status      # is AFK running, and what is it serving?
afk service stop        # the same as afk unpair
afk service start       # start it by hand
```

Session names are unique among live sessions: a second session in the same folder is `name-2`,
then `name-3`. Ended sessions keep their name for 24 hours, then are removed.

`afk ls`, `afk kill`, `afk attach` and `afk devices` do not start AFK: when it is not running
they print a hint and exit 2; other failures exit 1. Only the daemon creates the configuration and
the local token: client commands read them and change nothing. After attaching, the exit code is 1
if the connection to the daemon was lost, and otherwise the session's own exit code.

Configuration, the hashed pairing tokens and logs live in `%LOCALAPPDATA%\afk\` (`config.json`,
`logs\`, where the daemon deletes log files last written more than 14 days ago when it starts).
The default port is 2350. With `bind` set to `"tailscale"` (the default) and no Tailscale
address yet, the daemon waits up to 30 seconds for one, then listens on loopback only and starts
listening on the Tailscale address when it appears.

The commands `afk exec`, `afk hook` and `afk statusline` are hidden: session shells and the agents
call them, you do not.

### Optional: make plain `claude` start an AFK session

AFK never installs this for you. To have `claude` in your own PowerShell behave like
`afk claude`, add a function to your PowerShell profile (`notepad $PROFILE`):

```powershell
function claude { afk claude @args }
```

Do not put a `claude.cmd` earlier on `PATH` instead: sessions look up the real `claude` on `PATH`
and would find the shim. Inside AFK sessions this function is replaced by the session's own, so
nothing loops.

## Android app

### Pairing

Run `afk pair` on the laptop. In the app, tap **Scan QR code** and scan the code it prints: the
app tests it and opens the sessions list. Or tap **Type the details instead**, type the host,
port and token, and tap **Connect**. The token is shown once: to pair again, run `afk pair`
again. One phone is paired at a time.

**Unpair** in the app's Settings and `afk unpair` on the laptop do the same: they unpair the
phone, end every session and stop AFK, after asking. When the laptop unpairs the phone, the app
goes back to the pairing screen by itself.

### What it does

- **Sessions:** every session on the laptop, updated live, with the sessions that need you first.
  Search by name, folder or branch, and filter by state or agent. The strip at the top shows the
  laptop's name, RAM and CPU. Long-press a session to rename it, mute its notifications, hide
  it from the phone (it keeps running on the laptop) or kill it. Ended sessions leave the list.
  While the connection is down, a banner at the top of every screen says so and the last known
  list stays usable.
- **Terminal:** the session's real terminal, the same screen as the laptop window. Tap it and
  type: there is no separate text box. A key bar adds Esc, Tab, Ctrl and the arrows; pinch to
  zoom, long-press to copy and paste. While the phone shows the terminal, Claude's own status
  line is hidden, since the app's strip shows the same. Codex sessions start without Codex's
  status line, on the laptop too.
- **Chat:** the agent's conversation as messages, tool calls and sub-agents, with a text box to
  send the next prompt. Markdown renders: headings, lists, quotes, code and tables. Tap a sub-agent to open its thread. A plain shell has no chat.
- **Status strip:** the model, thinking level, context, cost and more, under the tabs.
- **Questions:** when an agent asks a question or for permission, a card in the chat shows the
  choices. Tap one to answer, or **Other…** to type one. The terminal shows the agent's own.
- **New session:** pick a folder on the laptop, a name if you want one, the agent (Claude, Codex
  or a plain shell), its flags and an optional first prompt. Its window opens on the laptop.
- **Settings:** the laptop's name and connection, keeping the laptop awake while agents work
  (off by default), disconnecting the phone while every agent keeps running, unpairing, which notifications to get and their sound, the terminal's font size, key bar and
  swipe between tabs, the theme, the status strip's chips, and the licences.

### Notifications

The app keeps one connection to the laptop in a foreground service, shown as a "Connected to"
notification, and starts it again when the phone restarts. It notifies you when a session needs
your input (with the question's first choices, or Allow and Deny, as buttons), when an agent
finishes its turn (with an inline Reply that sends your next prompt), and when a sub-agent
finishes. The session you have open does not notify, and neither does one you muted. Each kind
can be turned off in Settings, where **Sound and vibration** opens Android's settings to pick a
sound for each.
For notifications to arrive while the phone sleeps, exempt the app from battery optimisation:
see [Battery](#battery).

### Themes

Graphite, Ember, Aurora and Phosphor, each light or dark or following the phone, plus Dynamic
(colours from your wallpaper, Android 12 and later). **Always dark terminal** keeps the terminal
dark in light mode.

### Screenshots

Captured on a phone in Aurora, dark mode.

![Sessions list](docs/screenshots/sessions.png)
![Terminal](docs/screenshots/terminal.png)
![Chat](docs/screenshots/chat.png)
![A question in the chat](docs/screenshots/question.png)
![Settings](docs/screenshots/settings.png)

## Limitations

- AFK shows only the sessions it started. A `claude` or `codex` started without `afk` is not
  listed; see [make plain `claude` start an AFK session](#optional-make-plain-claude-start-an-afk-session).
- The daemon is Windows-only for now: it depends on ConPTY and a Windows keep-awake request. The
  CLI and the tests also run on Linux in CI, but the product targets Windows 11.
- Stopping or restarting the daemon ends every session and clears the list. While the daemon keeps
  running, ended Claude and Codex sessions are kept for 24 hours (the retention setting); the
  phone does not list them. Ended shell sessions are removed at once.
- The Codex chat view is thinner than Claude's.
- A free-text answer to a multi-select question is refused; use the terminal view for that.
- Codex approval prompts are not detected: a Codex session waiting for an approval still shows as
  working, and the phone gets no card or notification for it. Answer it in the terminal view.
- AFK runs your own Codex `notify` program without a shell, so it must name a program, for
  example `notify = ['powershell', '-File', 'C:\scripts\notify.ps1']`, not a `.cmd` or `.bat`
  script, which Windows cannot start that way.
- A few Claude prompt keystrokes are not yet verified from the phone. See
  [docs/notes/prompt-keystrokes.md](docs/notes/prompt-keystrokes.md).
- Resuming a session whose command carried a prompt (`afk claude "fix the tests"`) passes that
  prompt to the resumed agent again, so it starts by re-sending it.
- A second window at a different size (`afk attach`) can redraw imperfectly until the session next paints.
- `npm run dev` in `service/` needs `npm run build` first, because sessions call `dist/cli.js`.

## Battery

The app's foreground service keeps the connection open, but Android's battery optimisation can
still stop it while the phone dozes, and some phone makers stop background apps sooner. Exempt
AFK from battery optimisation; the app does not ask for this itself. On most phones the setting
is under Settings → Apps → AFK → App battery usage → **Unrestricted**; on older Android versions,
Settings → Apps → Special app access → Battery optimisation → All apps → AFK →
**Don't optimise**. The exact path varies by phone maker.

## Documentation

- [How AFK works](docs/how-afk-works.md), in plain steps
- [Design spec](docs/superpowers/specs/2026-10-30-afk-design.md)
- [Architecture notes](docs/architecture.md)
- [Wire protocol v1](protocol/protocol.md)
- [Changelog](CHANGELOG.md)
- [Contributing](CONTRIBUTING.md)
- [Service implementation plan](docs/superpowers/plans/2026-10-30-afk-service-plan.md)
- [Android implementation plan](docs/superpowers/plans/2026-10-30-afk-android-plan.md)
- [Android QA checklist](docs/qa-checklist-android.md)
- [Android follow-ups and known limitations](docs/android-follow-ups.md)
- [Android design decisions](docs/android-decisions.md)
- [Releasing](docs/releasing.md)

## License

[MIT](LICENSE)
