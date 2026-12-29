# Phone QA feedback

Findings from the phone pass of `docs/qa-checklist-android.md`. `[x]` = fixed in code (the
phone re-test comes after all fixes). The fix log is at the end.

## Whole-repo task

- [x] **Scan the whole repo and its full git history for anything that should not have been
      pushed.** The repo is now public, so everyone can read every commit. Look for: keys,
      keystores, passwords, tokens, personal paths, emails, phone or laptop names, device ids,
      pairing tokens, `.env` files, screenshots showing private data. If something is found,
      list it and decide with the owner whether to rotate it or rewrite history.

## Section 1: Before you start

- [x] **1. Daemon not running.** (running after `afk service start`) `afk service status` said not running. Gave the start command
      (`afk service start`). Open question: why was it not running when `afk service install`
      was done earlier? Check that the scheduled task survives a reboot and logoff.
- [x] **2. Instrumented tests.** Skipped. The owner says they passed in an earlier run.
- [x] **4. Sessions started without AFK.** Question: can the app show sessions that were
      started outside `afk`? Answer: no, the daemon only knows sessions it launched. Decide
      whether to say so in the README or to build it (future list).

## Feedback session 01 (Section 1)

- [x] **S1-1. First-time setup is not explained in the app.** Nothing says to start Tailscale,
      or to run `afk service start`. When the app is not connected, the pairing screen should
      show the steps: install and open Tailscale on both devices, run `afk service start`,
      run `afk pair`, then scan.
- [x] **S1-2. Building the release APK takes too many steps.** Add one script that sets the
      signing variables (asking for the password), builds, and installs on the phone.
- [x] **S1-3. Release APK would not install.** Error "App not installed as package conflicts
      with an existing package" after uninstalling AFK. The file `app-release.apk` was dated
      today, so the build did run. Cause confirmed: a leftover install shown in Settings → Apps as "App not installed for this user". Uninstalling it there fixed it. The checklist step does not say
      where the APK is or how to send it. Make the install step in the checklist plain, and
      the script from S1-2 should do the install.
- [x] **S1-4. Add checks for detach and closing the connection.** The checklist has none.
      Cover `afk attach`, the `Ctrl+]` then `d` detach, and ending a session from the phone
      versus the laptop. Owner wants to review this once.

## Feedback session 02 (Section 2: Pairing)

All eight checks worked. Notes:

- [x] **S2-1. Redesign the "Pair with your computer" screen** for better look and flow. Fold in
      the setup steps from S1-1.
- [x] **S2-2. Name confusion.** The name typed at `afk pair` ("Device name") is the phone's
      name in `afk devices`. The app's "Connected to X" shows the laptop's own hostname
      ("Amaan"), so changing the typed name never changes it. Make the two clear: label the
      prompt "Name for this phone", and decide whether the laptop name can be set too.
- [x] **S2-3. Test connection and Save should be one button.** Show only **Test connection**
      until the test passes, then show **Save**. Show "Connected to X" as a small pop-up at
      the bottom (snackbar), not as text in the form.

## Feedback session 03 (Sections 2 follow-up and 3: Sessions list)

- [x] **S2-2 update. Let the owner set the laptop's display name** (what the phone shows in
      "Connected to X" and the top strip), not only the computer name. Also make the
      `afk pair` terminal output nicer: clear steps, the QR code, host, port and token laid
      out plainly.
- [x] **S3-1. Terminal and chat box both take typing** in a session, which is confusing. Owner
      says leave it for now. Revisit.
- [x] **S3-2. Chat view does not work.** Only the Terminal tab works. Find out which session
      types it was tried on (Claude, Codex, shell). Shell has no chat by design. If Claude or
      Codex show nothing, this is a bug, and possibly the transcript-format risk from the
      future list. Check the daemon log.
- [x] **S3-3. Killing a session from the laptop is awkward.** `afk kill <id>` needs the id
      from `afk ls`. Let `afk kill` work with no id from inside a session window (kill the
      session that window is attached to), and also accept a session name.
- [x] **S3-4. Remove ended sessions from the phone.** Ended sessions can only be killed, not
      cleared. Add a Delete / Clear action for ended sessions (and maybe "Clear all ended").

Section 3: all 9 checks passed.

## Feedback session 04 (Section 3 follow-up and Section 4: Notifications)

Section 4 is blocked until the items below are fixed. Screenshots showed a Claude session on
Fable 5.2 in auto mode.

- [x] **S3-2 update. Hide the Chat tab for shell sessions** (they have no chat).
- [x] **S3-5. Ended shell sessions cannot be resumed, so remove them from the phone
      automatically** when they end or are killed. Ended Claude and Codex sessions stay
      (they can be resumed), and get the Delete action from S3-4.
- [x] **S4-1. "Choose a folder" in New session shows "Not connected"** after a while, although
      the phone is connected. Find the cause (folder browse request failing or timing out).
- [x] **S4-2. Show errors and short messages as a pop-up at the bottom** (snackbar), the way
      "Connected to X" should be (S2-3), everywhere in the app, not as text in the screen.
- [x] **S4-3. Session stays listed after Claude exits at the trust prompt.** Ran `afk claude`,
      got "Do you trust this folder?", pressed Ctrl+C, Claude exited, and the app still
      listed the session. The shell inside is probably still alive, so the session is not
      "ended". Decide: end the session when the launched agent exits before it starts, or
      show it as "agent exited".
- [x] **S4-4. Hide Claude's own status line in the terminal view.** It is cropped and cut off
      on the phone, and the app has its own strip. Also, its icons show as empty boxes
      (missing glyphs) in the terminal font.
- [x] **S4-5. Status strip chips do not all show.** Turned on Model, Thinking, Cost, Context
      used and Session time. Only Model, Cost and Session time appear. Thinking and Context
      used are missing. Check whether the status-line data carries them.
- [x] **S4-6. Composer Send needs two taps.** Typing in the app's reply box and tapping Send
      puts the text into Claude's input bar, but Claude does not submit it until Enter is
      sent again. Send must submit it in one tap. Same check in the Terminal tab's composer.
- [x] **S4-7. Chat view drops parts of the conversation.** Compared Terminal and Chat for the
      same session. Chat showed the user's prompts and Claude's closing sentence, but left
      out the question's answers ("Which color do you like? → Blue", "favorite number? → 7").
      Claude's question appeared as plain text with no options and no card, so a pending
      question could not be answered from Chat. Screens: the colour question and the
      "morning person or night owl" question (2 options plus "Type something").
- [x] **S4-8. Custom notification sound.** Let the owner choose or set a sound for AFK
      notifications.
- [x] **S4-9. Permission notification with nothing to answer in the app.** Session was in auto
      mode. Allowed one permission in Chat. On the next question, a "needs your permission"
      notification arrived, but the app showed no Allow / Deny prompt. The Terminal view never
      asked for permission at all. Find what the hook reports and why Chat has no card.
- [x] **S4-10. Notifications replace each other.** For each new question, the "Needs your
      input" notification (with option buttons) appears, then is replaced within moments by a
      "needs your permission" one, so the options cannot be tapped. Probably the same cause as
      S4-9: the permission hook fires for the question tool itself. One notification per
      session should show the right kind and keep the options.

Section 3 and Section 4 re-test needed after these fixes. Notifications (Section 4) were not
completed.

Section 4 (Notifications): all 11 checks left unchecked on purpose. Re-run the whole section after S3-2 to S4-10 are fixed.

## Feedback session 05 (Section 5: Terminal)

Checks 1 to 14 worked.

- [x] **S5-1. Simplify typing and answering in the Terminal tab.** Choosing an option in the
      terminal means picking it in the terminal, then tapping Send in the bottom box. Two
      places to type is confusing (also S3-1). Aim for one input in the Terminal view: tapping
      an option or typing should send straight away. Needs a design decision before code.
- [x] **S5-2. Turn off swipe between Terminal and Chat by default** (check 12), and add a
      switch in Settings to turn it on.

## Feedback session 06 (Section 6: Chat)

Screenshots for these notes are saved outside the repo (they show personal paths) in
the owner's `afk-qa-screenshots` folder, next to the repo, as 1.png to 5.png: 1 and 2 = terminal vs chat
after two questions (S4-4, S4-7); 3 and 4 = terminal vs chat with a pending question (S4-7);
5 = chat after a sub-agent finished (S6-2). Do not commit them.

Passed: 2, 3, 11, 12, 13. Checks 4 to 9 (questions) were not run here: they were already
answered during Section 4 and failed there (S4-7), so re-run them after the fix.

- [x] **S6-1. Chat is less clear than the Terminal tab.** Make the chat easier to read
      (spacing, hierarchy, what is a message and what is a tool). Needs a design pass.
- [x] **S6-2. Chat shows internal text as the user's messages.** After a sub-agent finished,
      big blocks appeared as if the user sent them: `<system-reminder>`, an
      `<agent-message>` hand-back and a `<task-notification>` with ids and file paths. The
      chat must hide these machine-made messages (or show them as a small
      "sub-agent finished" line). Parse the transcript so only real user prompts show in
      the user bubble.
- [x] **S6-3. Commands cannot be run from the Chat tab.** Slash commands (such as /clear) and
      shell commands typed in the chat box do not work. Clarify what is wanted: send them
      through to Claude as typed text, or hide them. Terminal tab still runs them.

## Feedback session 07 (S6-3 follow-up and Section 7: Navigation)

- [x] **S6-3 update.** `/model` passes through to Claude, but the Chat tab shows no response
      and no model picker. The picker only appeared in the Terminal tab. When a slash command
      opens an interactive menu, Chat should say "open in Terminal" with a button that
      switches tabs.
- [x] **S7-1. About and licenses is too long.** The licence texts are big. Collapse each
      library's licence (tap to expand), keep the app's own licence at the top.
- [x] **S7-2. Resumed session has no laptop window.** Killed a session from the phone (its
      Windows Terminal window closed). Resume from the phone worked, but no window opened on
      the laptop. Cause: the daemon runs the session itself, and a laptop window is only an
      attached view. Decide: tell the user ("running on the laptop, attach with
      `afk attach <name>`"), offer an "open on laptop" action, or both.

Section 7: checks 1 to 10 passed except the notification ones (2, 3, 4, 5, 6, 7, 8), which are
blocked until Section 4 is fixed. Re-run them then.

## Feedback session 08 (S7-2 follow-up and Section 8: New session)

- [x] **S7-2 decision (owner).** Sessions started or resumed from the phone should also open a
      window on the laptop, attached to the session, so phone and laptop behave the same.
      Add a setting to turn it off. Today the daemon starts them with no window.

Section 8: all 5 checks blocked by S4-1 (the folder picker fails with "Not connected"). Re-run
the whole section after S4-1 is fixed.

## Feedback session 09 (Section 9: Settings)

Checks 1, 4 and 6 worked.

- [x] **S9-1. Keep-awake does not come back on the second toggle.** First time: on, the daemon
      showed in `powercfg /requests`, off, it went away. Turning it on again did not show
      the daemon again, even after restarting the terminal. Check whether the daemon
      re-requests the lock, or the phone does not resend the setting.
- [x] **S9-2. Keep-awake switch greys out late.** After turning Wi-Fi off, the switch only
      greyed out after it was tapped. It should grey out as soon as the connection drops.
- [x] **S9-3. Going offline and back created a duplicate session.** A Claude session
      (`api-server`) showed "Ended" after the connection came back. Resume continued it but
      also added a new session `api-server-2`. Find out: why it ended (did the daemon end it,
      or was it already gone), and why Resume left two entries.
- [x] **S9-4. Status strip switches do not work** except Model, Cost and Session time. Same
      problem as S4-5. Check each chip against what the status line sends.
- [x] **S9-5. Old paired phones pile up.** `afk devices` lists 4 phones besides the current
      one, left from earlier pairings. Unpair in the app does not remove the phone on the
      laptop. Make the app's Unpair also revoke its own token on the laptop, and let
      `afk devices` show when each phone was last seen.

## Feedback session 10 (Section 10: Theme & icon)

Checks 1 to 8 worked, except the note below.

- [x] **S9-5 update (owner confirmed).** Unpair in the app must automatically revoke the
      phone on the laptop, with no `afk unpair` needed.
- [x] **S10-1. Search box keeps focus.** After long-pressing in the search box (paste /
      autofill menu), tapping outside does not remove focus or close the keyboard. Tapping
      outside any text field should clear focus.
- [x] **W-1. Write a plain walkthrough of how it all works**, then check the app against it:
      how a phone connects (pair, token, reconnect), how a connection closes, how sessions
      are created (laptop and phone), how they end, how they are kept (retention, resume),
      and what happens to sessions when the phone unpairs, the app closes or the daemon
      stops. Triggered by: after Unpair and pairing again, a session resumed from the phone
      was still running. Check what is intended and what is a bug.

## Section 11: Accessibility

Skipped on purpose: the owner does not use TalkBack. The 7 checks stay unchecked.

## Feedback session 11 (Section 12: Offline / reconnect)

Checks 3, 4 and 6 worked.

- [x] **S12-1. Offline banner appears too late.** It only showed after Wi-Fi came back and the
      app reconnected, not within a minute of going offline. It must show while offline.
      Also change the look: a banner or snackbar that drops in from the top (owner's wording:
      "a popup from top", like a snackbar). Same for the "Connection refused: unauthorized"
      message (check 5, which showed the right text).
- [x] **S12-2. Sessions go blank when offline.** The last known list and sessions should stay
      visible (the checklist says so). Instead they went blank, so nothing could be typed or
      sent, and no "Not connected" message appeared. Keep the last screen, disable Send
      with a clear note, and show "Not connected" if the owner still taps it.

## W-1 walkthrough

The walkthrough is in `docs/how-afk-works.md`. Each line was checked against the code (not on the
phone). Result per line:

Matches the code:

- Token shown once, only hashes stored. Wrong or revoked token is refused and the phone stops retrying.
- Reconnect with growing pauses and a banner. Connection kept by the background service, so closing the app keeps it.
- Unpair forgets the laptop on the phone. Sessions keep running through a drop, a closed app, or Unpair.
- Closing a laptop window, or Ctrl+] then d, leaves the session running.
- Ended sessions stay 24 h. Ended shell sessions cannot be resumed.
- Resume keeps the old name if no running session has it.
- Stopping the daemon ends every session and clears the list.
- `afk devices` shows when each phone last connected.

Differs from what the owner expects (already logged above):

- Unpair does not revoke the phone on the laptop. Owner confirmed it should. **S9-5.**
- A session started or resumed from the phone opens no laptop window. **S7-2.**
- When Claude quits, the session stays running with its shell. **S4-3** (decide: end it, or show "agent exited").
- Ended shell sessions stay until pruned. **S3-5.**
- Offline, the session view goes blank. **S12-2.**

Open, not explained yet:

- **S9-3 duplicate.** Resume only gives `-2` if another running session had the name. Check the daemon log for the session ids around the time `api-server-2` appeared.

Owner's question on re-pairing (a session resumed from the phone was still running after Unpair
and pair again): intended. Sessions belong to the daemon, so Unpair and pairing do not touch them.
The bug is that the old phone can still connect until `afk unpair` (S9-5).

Section 13 (detach, closing a session) is now in the checklist as "Detach and closing", between
Offline and Release. Sent for testing.

## Feedback session 12 (W-1 review: connection and session lifecycle)

- [x] **W1-1. Tie the service to pairing, not to logon.**
      - `afk pair` starts the AFK service first. Then it asks the user to start Tailscale and
        waits until they say yes. Only then does it pair (QR code, token).
      - `afk unpair` removes the phone from `afk devices`, ends every session (closing their
        windows), and stops the service.
      - Owner's answers:
        - **No start at logon, ever.** The service runs only after `afk pair`. Reason: once
          open source, anything that starts at logon would worry new users into deleting it.
          Drop the logon task. After a laptop restart, the phone cannot connect until
          `afk pair` runs again.
        - **One phone, one laptop** for now.
        - **The app's Unpair does the same as `afk unpair`** (replaces S9-5).
        - **Unpair ends everything** (owner chose this over "cut the link only", so nothing is
          left behind): cancel the phone's token, end every session and close its window,
          stop the service. Before doing it, both the app's Unpair and `afk unpair` warn
          plainly that this stops all AFK sessions on the laptop, and ask to confirm.
        - **A laptop restart unpairs the phone.** Every `afk pair` makes a new token and
          replaces the old pairing (one phone). Since the service only starts through
          `afk pair`, a restart leaves the old token useless.
        - Why the phone stayed connected after restarts until now: the service started at
          logon and the laptop kept the phone's token, so the phone simply reconnected.
      - Still open:
        - When the phone's old token is refused ("unauthorized"), the app should drop the
          pairing and show the pairing screen, instead of retrying. Suggested; confirm.
        - Can AFK check that Tailscale is running itself, instead of asking?
- [x] **W1-2. Name field in New session on the phone.** Let the user type the session's name
      when starting it (the folder name stays the default). The daemon already accepts a name.
- [x] **W1-3. No session ever runs hidden.** Every session started or resumed, from the laptop
      or the phone, must have a visible window on the laptop. This replaces the S7-2 decision:
      no setting to turn the windows off.
      - Follows from this (owner): a session cannot outlive its window. Closing the window
        ends the session, like any terminal, and the Ctrl+] then d detach goes away.
      - Section 13 checks 1 to 3 test today's detach (the session keeps running with no
        window). Read their results with that in mind.

## Feedback session 13 (Terminal with the keyboard open, mute, working without the phone)

Screenshots: `8.jpg` and `9.jpg` in the owner's `afk-qa-screenshots` folder, next to the repo,. Do not commit.

- [x] **S4-4 update: hiding Claude's status line is a must.** With the keyboard open it takes
      4 of the few visible terminal lines (8.jpg).
- [x] **S13-1. Terminal is hard to read with the keyboard open.** The keyboard, the reply box,
      the app's strip and the key bar leave about 10 lines, and the view jumps up (8.jpg).
      Find ways to give lines back while typing: hide Claude's status line (S4-4), make the
      strip and key bar smaller or hide them while the keyboard is open, keep the view pinned
      to the bottom. Goes with the one-input design in S5-1.
- [x] **S4-6 update: the sent prompt comes back into Claude's input.** Typed in the reply box,
      Send filled Claude's input, a second Send submitted it. Switched apps while it worked.
      On return, Claude's input held the same prompt again, under a "History 57/57" line
      (9.jpg). That line means Claude received an Up-arrow (history recall). Find what sends
      it when the app comes back (the terminal view regaining focus, or a resize).
- [x] **S13-2. Mute one session (build now, not future).** A per-session switch that stops
      notifications for that session only. Show a muted mark on its card.
- [x] **S13-3. Using AFK without the phone must keep working** (conflict with W1-1).
      The owner starts agents with `afk claude` in case they step out, and pairs only if they
      do. Sessions need the service, and W1-1 says the service starts only at `afk pair`.
      Suggested: `afk claude`, `afk codex` and `afk shell` start the service themselves when
      it is not running; `afk pair` later only adds the phone, and the sessions already
      running show up on it. **Confirmed by the owner:** any `afk` command that needs the
      service starts it when it is not running. Still never at logon.
- [x] **S13-4. Do less work while no phone is connected.** Owner asked to skip tracking until
      pairing, to cut load. Plan:
      - Pause while no phone is connected: the RAM and CPU check (every 5 s), and reading the
        agent's conversation file for the Chat tab (it is on disk, so it can be read from the
        start when a phone connects).
      - Must keep running: the copy of each session's screen (a phone that pairs later needs
        the current screen, and the laptop window reads it too), and the agent's status
        reports (keep-awake and `afk ls` use them).
      - Measure the service's CPU with and without a phone first, so the saving is known.

Order from here (owner): no more testing now. Fix the logged issues first, starting only when
the owner says go. Then test Section 13 and re-run the blocked sections.

## Section 14: Release

Deferred on purpose until after the fixes. Checks 1 to 3 publish a release (tag), and check 4 (README screenshots) should be taken after the UI changes. Do not push a tag unasked.

## Re-test round 2 (2026-11-13, new APK)

Findings from the phone re-test after the fixes. Screenshots: `10.png` to `13.png` in the
owner's `afk-qa-screenshots` folder, next to the repo. Do not commit.

New session

- [x] **R2-1. A session started from the phone opens no window on the laptop.** The session
      starts and works on the phone, but no window shows on the laptop.
- [x] **R2-2. Text typed in the terminal is not carried over to Chat.** Before, text typed
      into Claude's input in Terminal showed in the Chat text box after switching tabs. Now
      the Chat box is empty.
- [x] **R2-3. Hide "bypass permissions on" in the phone's terminal.** Show it as a chip on
      the session's card in the sessions list instead.
- [x] **R2-4. New session stopped working.** It worked earlier in this round; later, starting
      a new session failed with a message like "Not able to connect to laptop". Some time
      later it worked again by itself. The offline banner was not showing, and the Claude
      session kept running fine at the same time, so the owner thinks the connection had
      not dropped. Look first at the New session screen and its own requests to the laptop
      (the folder list and the start request).

Pairing

- [x] **R2-5. Move the pairing steps to the centre of the screen.** Change the layout so the
      instructions sit in the middle.

Terminal

- [x] **R2-6. The terminal sometimes freezes.** Mostly while scrolling back through the
      output. Only going back and opening the session again fixes it.
- [x] **R2-8. The keyboard suggests no words in the terminal.** In Chat it does. Fix it if
      it can be done. The catch to check: the terminal sends each key to the laptop as it
      is typed, and word suggestions need the keyboard to hold a word back and change it.
- [x] **R2-9. The terminal stops responding after switching apps.** Leave AFK for another
      app, come back to the terminal: it takes no input. Only going back and opening the
      session again fixes it. Likely the same cause as R2-6.
- [x] **R2-10. Claude's status line came back.** After a reply finished, the status line
      (model, thinking, totals) showed again under Claude's input box (12.png).
- [x] **R2-11. Kill from the session's menu leaves you on a dead terminal.** After Kill the
      screen stays open showing "Claude · ended" and the laptop's shell prompt, and takes no
      input (13.png). Expected: go back to the sessions list. The ended card staying in the
      list is by design (for Resume and Delete).

Chat

- [x] **R2-12. After `/compact`, Chat shows the compaction summary as if you typed it.** A
      large bubble on your side holds Claude's summary text ("If you need specific details
      from before compaction ... Continue the conversation ..."), then `/compact`. The
      terminal shows only "Compacted" (10.png, 11.png).

State

- [x] **R2-7. A cancelled prompt leaves the session on "working".** Typed into Claude's input
      in Terminal, pressed Enter by mistake, pressed Esc at once. Claude cancelled and put
      the text back (correct), but the session still shows "working", not "idle".

## Re-test round 3 (2026-12-07)

Owner's note: the UI and UX need more care. Screenshots stay with the owner. Do not commit.

Pairing

- [x] **R3-1. "Type the details instead" sits on the left and looks like a link.** It should
      be a centred button.
- [x] **R3-2. Typing the details should replace the Scan option, not add a form under it.**
      Scan and Type act as a switch: one or the other shows.

Settings

- [x] **R3-3. The "Always on" switch should be off by default.** Owner: this is "Keep laptop
      awake while agents work". New installs only: a laptop that saved the switch keeps it.

Sessions

- [x] **R3-4. An ended session still opens.** Nothing can be done inside it (it shows the
      laptop's shell prompt and "Claude · ended"), so there is no point showing it.
      Owner: ended sessions leave the phone's list on their own; no Resume from the phone.
      This replaces S3-4 and R2-11 (ended card kept for Resume and Delete).
- [x] **R3-5. Soft Kill.** A way to stop following a session from the phone only, without
      stopping the agent on the laptop. Owner wants both: hide one session from the phone,
      and disconnect the whole phone with every agent left running. Turning off Tailscale or
      closing AFK must never stop anything on the laptop. Checked: a phone dropping off ends
      nothing; only closing the laptop's own window ends a session.

Chat

- [x] **R3-6. Chat shows markdown as raw text.** Headings (`##`) and tables (`| --- |`) show
      as typed. Render them.

Terminal

- [x] **R3-7. The terminal freezes after leaving the app, every time.** On Chat, leave the
      app, come back, switch to Terminal: it does not scroll or move, typing still reaches
      the laptop. The same happens when leaving the app from Terminal. Going back and opening
      the session again fixes it. R2-6 and R2-9 did not fix this.
- [x] **R3-9. Codex's status line still shows at the bottom of the terminal.** Claude's is
      hidden; Codex's is not.
- [x] **R3-10. A question shows twice on the Terminal tab.** Claude's own question in the
      terminal, and Chat's question card under it. Show only the terminal's. This replaces
      the choice of 2026-11-12 (card under the terminal).

State

- [x] **R3-8. A Codex session shows "finished" while it is working.** The terminal shows
      "Working (2m 34s · esc to interrupt)" while the title says "Codex · finished".
      Cause found: it was the session's first turn. Codex writes "turn started" when it
      creates its log file; the laptop finds the file a moment later and skips what is
      already in it, so it never saw the turn start.

## Feedback round 4 (2026-12-09, v0.1.0)

Screenshots stay with the owner. Do not commit.

Sessions

- [x] **R4-1. Use the Claude session's own name.** A session started on the laptop, renamed
      there (`/rename`) and resumed, shows the folder name on the phone. Use the session's
      own name when it has one.
- [x] **R4-2. Show the laptop's battery** (percent and charging or not) next to RAM in the
      top strip.

Status strip

- [x] **R4-3. Context as a number, not a percent.** Offer the tokens used (for example
      `ctx 98k`), not only `ctx 10%`.

Chat

- [x] **R4-4. No slash-command suggestions in the Chat box.** Typing `/mode` suggests
      nothing; the laptop's Claude does.
- [x] **R4-5. Group runs of tool calls.** Several Bash/Write rows in a row should fold into
      one collapsed row that opens to show them all.
- [x] **R4-6. The Chat box loses its draft.** Type, go back to the list, open the session
      again: the text is gone. The Terminal keeps it.
- [x] **R4-7. Blank space under the Chat box.** Sometimes, when the box takes focus, a large
      empty area shows between the box and the keyboard.
- [x] **R4-8. Chat does not show what the agent is doing.** The title says "working", but
      Chat ends at the last message. The Terminal shows the running command and
      "Slithering… (thinking with high effort)".

## Feedback round 5 (2026-12-11, v0.2.0)

Screenshots stay with the owner. Do not commit.

- [x] **R5-1. No battery in the top strip.** RAM and CPU show; the battery does not.
- [x] **R5-2. Chat can't read a permission request.** The card says "unknown" and "Claude needs
      your permission"; only the Terminal shows the command.
- [x] **R5-3. Colour inline code in Chat.** Short `code` bits look like the text around them.
- [x] **R5-4. New app icon** in `assets/icon.png`.
- [x] **R5-5. Send files from the phone** to a session (asked 2026-12-11).

## Feedback round 6 (2026-12-11, v0.2.0)

Screenshots stay with the owner. Do not commit. Designs: the "AFK round 6" canvas (approved).

- [x] **R6-1. Tab not remembered.** A session left on Chat opens on Terminal again.
- [x] **R6-2. Groups.** Group sessions as the owner likes; Status and Type filters redone.
- [x] **R6-3. New version notice**, checked once when the app opens.
- [x] **R6-4. `<pasted_content id="…">` tags** show in Chat around pasted text.
- [x] **R6-5. "Reconnecting" after leaving the app or locking the phone.** Show the background
      setting where this appears.
- [x] **R6-6. No Esc in Chat**, and a cancelled message still shows there.

## Feedback round 7 (2026-12-14, v1.0.0)

Screenshots stay with the owner. Do not commit. Designs: the "AFK round 7" canvas (approved).

- [x] **R7-1. Group ⋯ menu** sits right after the name, at a different place on each heading.
- [x] **R7-2. Gap above the Chat key row** is too large.
- [x] **R7-3. Gap after the paperclip** is wider than the gap before send.
- [x] **R7-4. Esc in Chat** stops the message but does not put it back in the Chat box.
- [x] **R7-5. Chat scrolls itself** while typing a long answer under a long message.
- [x] **R7-6. Chat does not say a shell is running.**
- [x] **R7-7. Notify only when all done**, per session, also from a long press in the list.

## Feedback round 8 (2026-12-15, v1.0.1)

Screenshots stay with the owner. Do not commit.

- [x] **R8-1. Chat opens blank** for a few seconds; a long thread's history is 0.5 to 4 MB.
  Now shows a spinner, and opens with the latest 100 events; older ones load on scrolling up.
- [x] **R8-2. Links in Chat** (such as a Sources list) cannot be tapped.

## Feedback round 9 (2026-12-16, v1.0.1)

Screenshots stay with the owner. Do not commit.

- [x] **R9-1. Chat says "Thinking…"** while the main thread has answered and only waits for a
  background agent. Now says "Waiting for 1 background agent", as the terminal does.
- [x] **R9-2. A follow-up sent while Claude works** shows in the terminal but not in Chat. Claude
  writes it only as a `queued_command` attachment, which the laptop skipped.
- [x] **R9-3. Chat shows "1 shell running"** while the terminal shows none. Claude had stopped
  the shell with TaskStop, which writes no task notice, so the laptop kept it running. The stop
  call's result now ends it.
- [x] **R9-4. Slash commands show no output in Chat.** Claude logs it as
  `<local-command-stdout>` after the command; the laptop now adds it to the command's event and
  the app shows it in a box under the command.
- [x] **R9-5. No way to turn notifications off.** Settings has a "Notifications" switch over the
  three kinds; off shows none and greys the three.
- [x] **R9-6. A new session in a grouped folder** joins that group when every other session in
  the folder is in it. The phone remembers the sessions it has seen, so only new ones move.
- [x] **R9-7. "Not connected" in the folder picker.** It asked the laptop once, as it opened; while
  the app was reconnecting that failed for good. Now it shows the sessions' folders and C:\, D:\,
  and lists again once connected.
- [x] **R9-8. `/exit` ended the session.** The laptop typed `exit` into the shell once the agent
  quit. Now the session stays at its shell; `exit` there, the window or Kill ends it.

## Feedback round 11 (2026-12-21, v1.0.2)

Screenshots stay with the owner. Do not commit.

- [x] **R11-1. A Chat message to Codex is not sent**; it stays in Codex's input box. Codex on
  Windows takes fast typing as a paste and drops the Enter after it. The app now sends the text as
  a bracketed paste, then Enter.
- [x] **R11-2. Renaming a Codex session** does not change its name in AFK. The laptop now reads
  Codex's list of conversation names (`session_index.jsonl`).
- [x] **R11-3. Several questions at once** (Claude's AskUserQuestion) show only the first in
  Chat. The card now has a step per question and a "Check your answers" step that sends them all.
- [x] **R11-4. Esc before Codex replies** leaves the stopped message in Chat. The laptop now
  reads Codex's rollback and removes it.
- [x] **R11-5. Text does not carry between Chat and Codex's input box**, and Esc does not give
  back the stopped message. Both now work for Codex.
- [x] **R11-6. Codex sub-agents** do not show in Chat. Each now opens as its own thread, and
  "Waiting for N background agent" counts them.
- [x] **R11-7. "Notify only when all done"** is not offered for Codex. It is now.
- [x] **R11-8. Codex approvals and questions** give no card or notification. Questions come from
  Codex's file; approvals through a hook AFK adds at launch, which Codex asks to trust once.
- [x] **R11-9. Codex commands left running** do not show as "1 shell running". They now do.
- [ ] **R11-10. Codex slash command output** is not in Chat. Codex does not write it to its
  file; not fixed.
- [x] **R11-11. The "finished" notification says the previous reply.** Claude can end its turn
  before writing the reply to its file; the laptop now takes the reply Claude sends with the end.

## Feedback round 12 (2026-12-26, v1.0.2)

- [x] **R12-1. Esc in Chat stops a Claude message but does not put it back in the Chat box.**
  Claude gives a message back only if Esc comes within about 1 to 2 seconds, before its reply
  begins, even unseen; in Terminal too. Now, if no reply text shows in Chat yet, the app puts
  Chat's copy back once the turn has stopped.
- [x] **R12-2. Chat showed another conversation than Terminal.** Not an app fault: test Claudes
  run from inside this session took its AFK id and hooks and told the laptop they were it. Probes
  now unset `AFK_SESSION_ID`; the session was pointed back at its own file.
- [x] **R12-3. The phone often does not read the `afk pair` QR code.** qrcode-terminal leaves a
  light border 1 square wide; scanners want 4. The laptop now draws 4, and the scanner also reads
  light-on-dark codes.

## Feedback round 13 (2026-12-28, v1.1.0)

- [x] **R13-1. Esc in Chat still did not put the message back, in a named conversation.** Claude
  writes the conversation's name into the line above its box (`──── Forvia Queries ─`), so the
  app did not find the box. It now reads that line too.
- [x] **R13-2. A message from another Claude session showed in Terminal, not in Chat.** Claude
  writes it as its own line, which Chat left out. It now shows as a card headed "From" and the
  sending session's name.

## Feedback round 14 (2026-12-29, v1.1.0)

- [x] **R14-1. Typing in Terminal jumped to Chat.** After a change from Chat to Terminal with the
  keyboard open, the keyboard stayed on Chat's box, out of sight: what was typed went there, and
  the screen scrolled to show it. A change of tab with the keyboard open now moves the keyboard
  to that tab's input, both ways.

## Fix log

Decisions taken before the fixes (owner, 2026-11-12):

- When Claude or Codex quits, its session ends. It can still be resumed from the phone.
- A refused token makes the app drop the pairing and show the pairing screen.
- `afk pair` checks Tailscale itself and waits only when it is off.
- `afk service install` and the logon task are removed.
- AFK stops itself when the last session ends, no phone is paired and no window is connected.
- Mute is kept on the phone.
- History is not rewritten; the sample project name was renamed.

Batch 0 (scan): no keys, passwords or tokens in any commit. Personal details in old commits
(author email, Windows user and computer name, folder paths) stay, by the owner's decision.

Batch 1 (laptop), done and unit-tested:

- **W1-1, S13-3, S9-5.** No start at logon. `afk claude`, `afk codex`, `afk shell` and `afk pair`
  start AFK in the background. One phone at a time. Every start begins unpaired. `afk unpair`
  (and `afk service stop`) says what ends, asks, then unpairs, ends every session and stops AFK.
  The app's Unpair uses the same message (`daemon.stop`); the app side is in Batch 3.
- **W1-3, S7-2.** A session from the phone opens a laptop window. A session ends when its last
  laptop window closes. The detach keys are gone.
- **S4-3.** A session ends when the agent it was started for quits.
- **S3-5.** Ended sessions that cannot be resumed are removed at once.
- **S3-3.** `afk kill` takes a name or an id, or nothing inside a session.
- **S9-3.** Cause: the ended entry stayed listed after Resume, so a second Resume made
  `<name>-2`. A resumed session now replaces the ended entry. Why the session ended while the
  phone was offline is still unknown.
- **S13-4 (part).** RAM and CPU are sampled only while a phone is connected. The chat-file reading
  is unchanged until its cost is measured.
- **S9-1.** Not a bug in the laptop code: keep-awake holds only while an agent is working (plus
  the grace time). Turning it off drops the hold, and turning it on again waits for the next
  working agent. To do in the app: show "active now" or "waiting for an agent" under the switch.

Batch 1, finished later:

- **S2-2.** The laptop can be given a name from the app (Settings → Laptop, tap the name).
- The old logon task is removed from the owner's laptop and the installed `afk` is rebuilt.

Batches 2 to 5 (2026-11-12). The laptop side is unit-tested. The app side is written but **not
yet built or run**: Gradle needs the owner's go-ahead.

Causes found:

- **S4-6 (Send needs two taps).** The app sent the text and Enter together. Claude reads text
  that arrives in one piece as a paste, and a paste does not submit. Now the text goes first
  and Enter 150 ms later. Same for the reply typed in a notification.
- **S4-6 update (the prompt comes back).** A swipe on the terminal sent Up-arrow keys (the
  terminal library does that on full-screen programs), and Claude reads Up as "recall the
  last prompt". The swipe home gesture is enough to do it. A swipe on Claude's screen now
  sends nothing. Likely cause, to confirm on the phone.
- **S4-7, S4-9, S4-10 (questions).** Claude reports its own question as a permission request.
  That replaced the question, so the card and its notification lost their options. A
  question is now kept. Answers were never shown in Chat; they are now.
- **S6-2 (machine text as the user's).** The laptop showed every "user" line of Claude's
  conversation file. Sub-agent hand-backs, task notices, reminders and command output are
  now left out; a slash command shows as typed.
- **S4-5, S9-4 (missing chips).** The laptop never read the thinking level, and Claude sends
  no context share early in a session. Both are filled now.
- **S4-1 (folder picker says "Not connected").** Most likely the drive list: it looked at
  every letter A to Z, and a letter that points nowhere can hang for minutes, past the app's
  10-second wait. The laptop now asks Windows for the drives. The app also says
  "The laptop did not answer" for a wait that ran out, not "Not connected". To confirm on
  the phone.
- **S4-4 (Claude's status line).** It is the owner's own status line, run through AFK. It is
  now not drawn while a phone shows that session's terminal.
- **S12-1, S9-2 (late banner, late grey-out).** The app only noticed a dead connection when
  its 30-second check failed twice. It now hears from Android at once that the network went,
  and checks every 10 seconds.
- **S12-2 (blank screens offline).** Not explained. The app keeps the last list in memory, so
  nothing in the code blanks it. Re-test with the faster banner.
- **S9-1 (keep-awake).** Not a bug (see Batch 1). The switch now says "Keeping the laptop
  awake now" or "Waiting for an agent to start working".

What changed in the app, by item:

- **S1-1, S2-1, S2-3.** New pairing screen: three setup steps, one large Scan button. A scan
  tests and saves by itself. By hand: one **Connect** button.
- **S3-1, S5-1, S13-1.** One place to type: the terminal itself (tap it). The text box is on
  the Chat tab only. A pending question shows as a card under the terminal. With the keyboard
  open, the tabs and the strip are hidden.
- **S3-2.** A shell session has no Chat tab.
- **S5-2.** Swipe between tabs is off; Settings → Terminal turns it on.
- **S3-4.** Ended sessions have **Delete**.
- **S13-2.** Mute per session, with a "Muted" mark on the card.
- **W1-2.** Name field in New session.
- **W1-1 (app side).** Unpair warns, then ends every session and stops AFK on the laptop. A
  refused token sends the app back to the pairing screen with a note.
- **S4-2.** Pairing failures and "Chat unavailable" now show as a snackbar. The one message
  left on the screen is "The terminal stopped", because it carries a Retry button.
- **S4-8.** Settings → Notifications → Sound and vibration opens Android's own sound picker
  for each kind.
- **S6-1.** Chat: tool calls are quiet one-line rows, messages have more room, turns are set
  apart.
- **S6-3.** A slash command sent from Chat shows "Commands show their result in the Terminal
  tab" with a **Terminal** button.
- **S7-1.** The two long licence texts open on a tap.
- **S10-1.** A tap on empty space lets go of the text field.
- **S12-1.** The banner drops in from the top on every screen.
- **S1-2, S1-3.** `android\install-on-phone.ps1` builds and installs in one step and handles
  the "conflicts with an existing package" case.
- **S1-4.** The checklist's last section is now "Closing a session" (no detach keys).
- **Before you start, 4.** README and the checklist say that only sessions started with `afk`
  are listed.

- **S13-4.** Without a phone connected, the laptop looks at each chat file every 2 seconds,
  not 4 times a second. It cannot stop fully: those files also tell AFK what each agent is
  doing. When a phone connects, the files are read at once. The saving was not measured.

Re-test round 2 fixes (2026-11-13). The laptop side is unit-tested. The app side is written but
**not yet built or run**.

- **R2-1 (no laptop window).** The laptop started the window without a console, so none showed.
  It now opens a real window titled "AFK". Checked on this laptop with a test program.
- **R2-2 (text not carried to Chat).** The Terminal lost its own text box, so nothing was
  shared. Opening Chat now moves what Claude's input box holds into the Chat box and erases it
  on the laptop. Going back pastes the Chat text into an empty input box, without Enter.
  Claude only, not Codex.
- **R2-3 (bypass line).** Owner chose to keep the line. The card shows a **Bypass** tag.
- **R2-4 (new session failed).** The phone is on Wi-Fi and mobile data. Losing either one made
  the app reconnect. It now reconnects only when no network is left. Likely cause, to confirm.
- **R2-5.** The pairing steps sit in the middle of the screen.
- **R2-6, R2-9 (terminal stops).** Likely cause: leaving the app cut Claude's output in the
  middle of a code, and the fresh screen was read as part of it. Fixed; a tap also links the
  keyboard again. Not reproduced: to confirm on the phone. Second possible cause: Claude asks
  for mouse input, so a swipe scrolls Claude's own view and a tap clicks in it. Re-test: did
  the freeze come right after a swipe?
- **R2-7 (stuck on "working").** A quick Esc before Claude answers leaves no trace in Claude's
  files. The laptop now ends the turn when Esc comes before the answer starts.
- **R2-8 (no word suggestions).** New switch, on by default: Settings → Terminal → Word
  suggestions. Letters still reach the laptop at once; a picked word replaces the typed one.
- **R2-10 (status line back).** Claude redrew it only on events. It now refreshes every 3 s.
- **R2-11 (dead screen after Kill).** Kill and Delete go back to the list.
- **R2-12 (`/compact` summary).** No longer shown as your message.

Design choices made without asking first (approved by the owner 2026-11-12):

- Terminal tab has no text box at all.
- The question card under the terminal is the same card as in Chat.
- The status strip moved from above the text box to under the tabs.
- Pairing: no separate Test and Save; a scan connects by itself.

Still open:

- **S9-3.** Why a session ended while the phone was offline.
- The service tests crash at random about one run in six. Cause found: this laptop runs
  Node 24.15.0, the version the README and CONTRIBUTING already warn about (a crash inside
  Node, exit code 0xC0000409). It is not from the Batch 1 changes. The same crash can stop
  AFK itself, which ends every session. Fix: install Node 24.22 or newer, or 22.23 or newer.
- Round 2 fixes: build the app, then check them on the phone (fix log above).

Re-test round 3 fixes (2026-12-07). Laptop side unit-tested. App side written; **not yet built
or run** (the owner tests the APK).

- **R3-1, R3-2 (pairing).** Scan and Type are a switch: a centred button swaps the bottom half.
  In Type, step 3 says to type the values and Connect takes Scan's place.
- **R3-3 (keep awake).** Off by default for new installs. A laptop that already saved "on"
  keeps it: turn it off once in Settings.
- **R3-4 (ended sessions).** Not listed or counted, and an open one goes back to the list.
- **R3-5 (Soft Kill).** Two parts. *Hide from phone* (session menu, long press): off the list
  and silent, still running on the laptop; a Hidden chip lists them, with Show on phone.
  *Disconnect this phone* (Settings → Laptop): no connection and no notifications, also after a
  restart; the list shows a Disconnected banner with Connect. Neither touches the laptop.
- **R3-6 (markdown).** Headings, numbered and nested lists, quotes, rules and tables render. A
  wide table scrolls sideways.
- **R3-7 (terminal freeze).** Cause found: Claude asks for all mouse motion (mode 1003) in SGR
  format (1006). The laptop's snapshot replayed only 1003, which the phone's terminal does not
  know, and never 1006. After leaving the app the phone had no mouse tracking on Claude's full
  screen, so a swipe did nothing; a resize (rotation, keyboard) made Claude ask again. The
  snapshot now sends 1000, 1002, 1003 and 1006. Laptop side: reinstall AFK on the laptop.
- **R3-8 (Codex "finished").** Cause found (see above). A first read of the rollout that ends
  inside a turn begun since the session started now marks it working.
- **R3-9 (Codex status line).** Codex sessions start with an empty status line
  (`-c tui.status_line=[]`): one short hint line stays. Hidden on the laptop window too.
- **R3-10 (question twice).** The card under the terminal is gone; Chat keeps it.

Still open after round 3:

- **R3-8, part 2.** The fix explains why the session never showed "working". "Finished" needs a
  turn-end during the first turn, and its source is not found: the log had nothing (normal
  level). If it shows again, start AFK with `--verbose` and read the log around that time.
- **Claude exited, window still open.** Such a card reads "Shell · idle" and stays listed: its
  shell still takes typing. Owner to decide whether it should leave the list too.

Round 4 fixes (2026-12-09). Laptop side unit-tested. App side written; **not yet built or run**.
Owner's choices: a name typed in AFK beats Claude's `/rename`; battery read once a minute, sent with
the RAM sample; the token chip on by default, the percent chip off.

- **R4-1 (name).** The laptop reads Claude's `/rename` from the conversation file, also from the
  history of a resumed one. A name typed in AFK wins.
- **R4-2 (battery).** `⚡82%` on mains power, `🔋82%` on battery, after CPU. The RAM text is now
  `10.0/13.9 GB` to make room. Nothing shows on a laptop with no battery.
- **R4-3 (context).** New chip "Ctx tokens", `ctx 98.2k / 200.0k`, on by default; it also turns
  on once for a phone that saved its chips before. The percent chip is now "Ctx %".
- **R4-4 (commands).** Typing `/` in the Chat box lists matching commands: the agent's built-ins,
  your own and the project's commands and skills, and enabled plugins. A tap fills it in.
- **R4-5 (tool rows).** Two or more tool calls in a row fold into "5 tools · Bash, Write".
- **R4-6 (draft).** Kept per session while the app runs (not after the phone closes the app).
- **R4-7 (gap).** Likely cause: the app did not ask Android to resize for the keyboard, so the
  window could also pan. Now set. To confirm on the phone.
- **R4-8 (activity).** While working, the last line of Chat reads "Running Bash: …",
  "2 sub-agents working" or "Thinking…".
- **Found while checking.** An idle Claude or Codex card said "Shell · idle"; it now says "Idle".
  Codex's context percent counted the whole session; it now counts what is in the context.
- Laptop side: reinstall AFK on the laptop for R4-1 to R4-4.

Round 5 fixes (2026-12-11). Laptop side unit-tested; app side unit-tested, **not yet run on the
phone**.

- **R5-1 (battery).** The laptop sent it; the app dropped it when reading the stats message.
- **R5-2 (permission).** The laptop now also listens to Claude's `PermissionRequest` hook, which
  comes as the prompt opens and names the tool and its input. The card shows the command, file or
  URL; a long command scrolls inside the card. Claude's own notice (about 6 s later, often with no
  tool) stays as a fallback and adds no second card. Not known: whether the hook fires for Bypass
  mode's "can't be sure it read this command" check; if not, that card still says "unknown".
- **R5-3 (code).** Inline code is teal on a faint teal tint, in every theme. Code blocks unchanged.
- **R5-4 (icon).** Redrawn as vectors from the PNG; outlines a little thicker to read at launcher
  size. Themed icon and `assets/icon.svg` match.
- **R5-5 (uploads).** 📎 next to the Chat box. Files go to the session's own folder on the laptop
  (`%LOCALAPPDATA%\afk\sessions\<id>\uploads`), deleted with the session; up to 50 MB each, sent
  in 512 KB pieces. The path goes into the message; Claude may read the folder without asking.
  Later (future list): from the Terminal tab, and Share to AFK from other apps.
- Needs: the 1.0.0 APK (R5-1, R5-3, R5-4, R5-5) and the laptop update plus a new Claude session
  (R5-2, R5-5).

Round 6 fixes (2026-12-11), in 1.0.0. Laptop side unit-tested; app side **not yet compiled**.

- **R6-1 (tab).** Each session opens on the tab it was left on; kept on the phone, so a restart
  keeps it.
- **R6-2 (groups).** Long-press a session, Move to a group. Groups show as headings that fold;
  a group's ⋯ menu renames, moves or deletes it (its sessions go to No group). Filters are one row
  of drop-downs: Group, Status (amber dot when something needs you) and Type. Kept on the phone.
  A resumed session starts in no group.
- **R6-3 (update).** Asks GitHub for the latest release once per app start; a card on the list
  links to its page. Later hides it until the next version.
- **R6-4 (paste).** Claude saves a paste wrapped in `<pasted_content>` tags. Chat drops the tags
  and folds the paste to 6 lines; a tap opens it.
- **R6-5 (reconnecting).** AFK already runs a background service; Android's battery limits still
  pause it. The Reconnecting banner has an Allow button while AFK is limited, and Settings has
  "Run in the background". Opening the app now retries at once.
- **R6-6 (Esc).** Chat has the Terminal's keys (Esc, Tab, Ctrl, arrows, Enter) under its box.
  Cause of the double message: Esc before any reply leaves the message in Claude's file, and the
  next one starts a second branch from the same point. The laptop now marks the old branch
  dropped and the app hides it.
- Needs: Gradle, the 1.0.0 APK, and the laptop update (R6-6).
