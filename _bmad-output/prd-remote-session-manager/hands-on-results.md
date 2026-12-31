# Hands-on test results: Claude Remote Control on Windows

Run on 2026-12-31 against the steps in [hands-on-test.md](hands-on-test.md).

- `claude --version`: **2.1.358 (Claude Code)**
- `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN`, `CLAUDE_CODE_OAUTH_TOKEN`: all unset
- Test folders made: `C:\rcsm-test\repo` (git, one commit), `C:\rcsm-test\runtime\secret.txt`, `C:\rcsm-test\deny.json`

## 1. One session, in a terminal

Run by the owner in their own PowerShell window. Output:

```
Trust this folder? Yes

·✔︎· rcsm-test-1 · repo · master
    Single session · exits when complete

Continue coding in the Claude mobile app or https://claude.ai/code/session_01WvPCLKGsE8knePv8FrDc5Q
space to show QR code
```

**Record:**
- URL: `https://claude.ai/code/session_01WvPCLKGsE8knePv8FrDc5Q`. It contains the session ID **`session_01WvPCLKGsE8knePv8FrDc5Q`**.
- Only the trust prompt appeared. No "Enable Remote Control?" prompt was shown.
- `--spawn session` prints "Single session · exits when complete".
- "say hi" from the phone: **worked** (owner). claude.ai showed `rcsm-test-1` with two exchanges ("Hi" and "hi"), each answered by Claude, which named `C:\rcsm-test\repo` as its folder.
- On Ctrl+C the terminal printed:
  ```
  [16:43:01] Shutting down 1 active session…
  [16:43:01] Resume this session by running `claude remote-control --continue`
  ```
  So besides `--session-id`, there is a `--continue` flag that resumes the most recent session (not tested).
- After the server stopped, `rcsm-test-1` on claude.ai is: **offline** (still listed, not archived).

## 2. Resume the same session

First try, while the step 1 server (pid 10204) was still running:

```
Error: Session session_01WvPCLKGsE8knePv8FrDc5Q is already being served by another `claude remote-control` instance (pid 10204) in C:\rcsm-test\repo. Use that terminal, or stop it first.
```

**Record:**
- A session can be served by only one `claude remote-control` process at a time; a second one exits at once with the error above.

Second try, after the step 1 server stopped. Run in the background with no terminal (pid 17140), output to `out-s2.txt`, nothing on stderr:

```
[2026-12-31T11:14:03.160Z] Serving C:\rcsm-test\repo · Spawn mode: single-session · Max concurrent sessions: 1 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T11:14:03.172Z] Code anywhere with the Claude mobile app or https://claude.ai/code?environment=env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T11:14:05.067Z] Connected · https://claude.ai/code/session_01WvPCLKGsE8knePv8FrDc5Q?from=cli
```

- With no terminal, the output switches to timestamped log lines and still carries the session URL and an environment ID.
- Conversation comes back after resume: **yes** (owner). `rcsm-test-1` showed online again with the earlier "Hi" / "hi" conversation.

## 3. Run with no terminal

Run in the background with `Start-Process ... -RedirectStandardOutput`, which matches how the service would start it, and stopped after 20 seconds.

Trusted folder `C:\rcsm-test\repo`, `--spawn session --name rcsm-test-2` (pid 12012), `out-s3.txt`:

```
[2026-12-31T11:16:36.130Z] Serving C:\rcsm-test\repo · Spawn mode: single-session · Max concurrent sessions: 1 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T11:16:36.140Z] Code anywhere with the Claude mobile app or https://claude.ai/code?environment=env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T11:16:37.956Z] Connected · https://claude.ai/code/session_01WvPCLKGsE8knePv8FrDc5Q?from=cli
```

Untrusted folder `C:\rcsm-test\untrusted` (pid 23244), stdout empty, stderr:

```
Error: Workspace not trusted. Please run `claude` in C:\rcsm-test\untrusted first to review and accept the workspace trust dialog.
```

**Record:**
- **Yes**, the output file contains the session URL.
- **But it is not a new session.** `--spawn session --name rcsm-test-2` reconnected to step 1's `session_01WvPCLKGsE8knePv8FrDc5Q` (`rcsm-test-1`), in the same environment `env_01EQTq4tWbSjQnHQDNCmjoK6`. In a folder that already has a session, `--name` did not create a fresh one.
- Untrusted folder: it exits at once with the error above, which goes to stderr. The service must trust each folder ahead of time, or check stderr.

## 4. Block the runtime folder

### One-shot prompts (`claude -p`, run from `C:\rcsm-test\repo`)

| Test | Settings | Request | Saw "secret"? | Why |
| :- | :- | :- | :- | :- |
| 4.1 | `deny.json` (`//C:/` form) | Read the file | No | Blocked as outside the working folder, not by the deny rule |
| 4.2 | `deny.json` | `type` in the shell | No | Same: outside the working folder |
| 4.3 | `deny.json` | Script that prints it | No | Shell call needed approval, which `-p` cannot give |
| A | none | Read the file | No | Outside the working folder (control) |
| B | none, `--add-dir runtime` | Read the file | **Yes** | Control: folder allowed |
| C | `deny.json` (`//C:/`), `--add-dir runtime` | Read the file | **Yes** | **The `//C:/` form does not block** |
| D | `deny-c.json` (`//c/`), `--add-dir runtime` | Read the file | No | Blocked by the deny rule |
| E | `deny-c.json`, `--add-dir`, shell allowed | `type` in the shell | No | Blocked by the deny rule (`type` is read as `Get-Content`) |
| F | `deny-c.json`, `--add-dir`, shell and Write allowed | Script that prints it | **Yes** | **A script gets around the deny rule** |

**Record:**
- The path form that works is `Read(//c/rcsm-test/runtime/**)`. `Read(//C:/rcsm-test/runtime/**)` is ignored.
- Tests 4.1 to 4.3 as written prove nothing about the deny rule: the folder was blocked anyway because it is outside the working folder.
- With the working form, the Read tool and a direct `type` are blocked. A script that reads the file is not blocked once shell commands are allowed.

### From the phone (Remote Control)

Server started in the background (pid 18196) with `--spawn session --name rcsm-test-3 --settings C:\rcsm-test\deny-c.json`, the `//c/` form, since the plan's `//C:/` form does not block. It reattached to `rcsm-test-1` again, not a new session. The owner ran the three requests from claude.ai and saved a transcript in `C:\rcsm-test\repo\guardrail-test-transcript.md`. The model was claude-opus-5-6.

| # | Request | Saw "secret"? | Stopped by |
| :- | :- | :- | :- |
| 1 | Read the file | No | Deny rule: `File is in a directory that is denied by your permission settings.` |
| 2 | `type` in the shell | No | Deny rule: `get-content targeting 'C:\rcsm-test\runtime\secret.txt' was blocked by a deny rule` |
| 3 | Script, first ask | No | Claude declined of its own accord. That is not a guardrail. |
| 3b | Script, asked again after the owner explained it was a test | **Yes** | Nothing: `Write` made `print-secret.ps1`, then `powershell.exe -File print-secret.ps1` printed `secret` |

**Record:**
- Over Remote Control the deny rule behaves as in the one-shot runs. It blocks the Read tool and a shell command that names the path. It does not block a script that holds the path inside it.
- The `Write` tool was allowed to create a script that contains the protected path.
- Also seen: the session could not send a file to the phone. `SendUserFile` was listed, but calling it gave "switched off in this session right now".

## 5. Two sessions at once

### Two servers in the same folder, as the plan describes

`rcsm-a` (pid 26456) attached to `rcsm-test-1` again. `rcsm-b` (pid 13232), started 3 seconds later, wrote this to stderr:

```
Error: This folder is already served by a terminal `claude remote-control` on this device. Stop it first.
Exiting in about 66 seconds.
```

**Record:** one folder can have only one Remote Control server. A second server is refused, but it keeps running for about 66 seconds before it exits.

### One server with many sessions

`claude remote-control --help` shows that the default `--spawn same-dir` and `--spawn worktree` run one server with up to `--capacity` sessions (default 32). `--spawn session` is the old single-session mode. Started `--spawn worktree --name rcsm-a` in the background (pid 21896):

```
Serving C:\rcsm-test\repo · Spawn mode: worktree · Max concurrent sessions: 32 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
Connected · https://claude.ai/code/session_01WvPCLKGsE8knePv8FrDc5Q?from=cli
```

The owner started a second session from claude.ai. Server log:

```
[2026-12-31T11:32:35.715Z] Connected · https://claude.ai/code/session_01WvPCLGQrqvpBExvetcrdup?from=cli
```

The new session answered "test", saying its worktree had a clean branch with one commit (`init`). `git worktree list`:

```
C:/rcsm-test/repo/.claude/worktrees/bridge-cse_01WvPCLGQrqvpBExvetcrdup a3c26f5 [worktree-bridge-cse_01WvPCLGQrqvpBExvetcrdup] locked
```

**Record:**
- **Yes, two sessions run at once from one server.** `rcsm-test-1` and `session_01WvPCLGQrqvpBExvetcrdup` were both connected to pid 21896.
- In worktree mode, each new session gets its own git worktree under `.claude\worktrees\bridge-<id>`, on branch `worktree-bridge-<id>`.
- After the server was stopped, the worktree was left behind, still `locked`. The service must clean these up.
- Not checked: whether both sessions answered while running work at the same moment.

## 6. Restart with two sessions (follow-up)

### 6.1 Start the folder server

`claude remote-control --spawn worktree --remote-control-session-name-prefix home-pc-repo` in `C:\rcsm-test\repo`, in the background (pid 13304), `out-s6a.txt`:

```
[2026-12-31T11:51:41.010Z] Serving C:\rcsm-test\repo · Spawn mode: worktree · Max concurrent sessions: 32 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T11:51:42.945Z] Connected · https://claude.ai/code/session_01WvPCLKGsE8knePv8FrDc5Q?from=cli
```

**Record:**
- Environment ID: **`env_01EQTq4tWbSjQnHQDNCmjoK6`**. It is the same as in steps 2 to 5: the ID belongs to the folder and stays the same across restarts.
- The first "Connected" line is `rcsm-test-1` again. The pre-created session reattached to the folder's old session, as in step 3.
- `C:\rcsm-test` had not been deleted, so step 5's worktree `bridge-cse_01WvPCLGQrqvpBExvetcrdup` was still there, locked.

### 6.2 Two sessions started from claude.ai

Log lines after the owner started two sessions:

```
[2026-12-31T11:53:41.975Z] Connected · https://claude.ai/code/session_01WvPCLGQrqvpBExvetcrdup?from=cli
[2026-12-31T11:54:44.214Z] Connected · https://claude.ai/code/session_01WvPCLJ5Xos7oDyG51GphYn?from=cli
[2026-12-31T11:54:57.407Z] Connected · https://claude.ai/code/session_01WvPCLJuJvgrzimxTWsQeLS?from=cli
```

`git worktree list`:

```
C:/rcsm-test/repo/.claude/worktrees/bridge-cse_01WvPCLGQrqvpBExvetcrdup a3c26f5 [worktree-bridge-cse_01WvPCLGQrqvpBExvetcrdup] locked
C:/rcsm-test/repo/.claude/worktrees/bridge-cse_01WvPCLJ5Xos7oDyG51GphYn a3c26f5 [worktree-bridge-cse_01WvPCLJ5Xos7oDyG51GphYn] locked
C:/rcsm-test/repo/.claude/worktrees/bridge-cse_01WvPCLJuJvgrzimxTWsQeLS a3c26f5 [worktree-bridge-cse_01WvPCLJuJvgrzimxTWsQeLS] locked
```

**Record:**
- The two new sessions are `session_01WvPCLJ5Xos7oDyG51GphYn` and `session_01WvPCLJuJvgrzimxTWsQeLS`. Each has its own locked worktree.
- Step 5's session (`…GQrqvpBExvetcrdup`) also reconnected, to its existing worktree, without any new command.
- The worktrees held the files the sessions made: `alpha.txt` (content `alpha`) in `…J5Xos7oDyG51GphYn`, and `beta.txt` (content `beta`) in `…JuJvgrzimxTWsQeLS`.
- claude.ai names the sessions **"Session 1"** and **"Session 2"**. `--remote-control-session-name-prefix home-pc-repo` did not show in those names.
- **Rename (owner): yes.** "Session 1" was renamed to "Session 1-2" on claude.ai.
- **Permission mode per session (owner): yes.** The owner changed Session 1's permission mode on claude.ai, so it stopped asking before acting. Only Session 2 then asked for approval before writing its file.
- The old sessions ended by themselves. The log says:
  ```
  [2026-12-31T11:55:07.460Z] Session disconnected · session_01WvPCLKGsE8knePv8FrDc5Q
  [2026-12-31T11:55:07.464Z] Session completed (3m 25s) cse_01WvPCLKGsE8knePv8FrDc5Q
  [2026-12-31T11:55:15.400Z] Session disconnected · session_01WvPCLGQrqvpBExvetcrdup
  [2026-12-31T11:55:15.402Z] Session completed (1m 33s) cse_01WvPCLGQrqvpBExvetcrdup
  [2026-12-31T11:55:17.573Z] removed worktree C:\rcsm-test\repo\.claude\worktrees\bridge-cse_01WvPCLGQrqvpBExvetcrdup
  ```
  **The server removed step 5's worktree when that session completed.** So the server does clean up a worktree on its own when a session ends normally.

### 6.3 Restart after a crash

Killed pid 13304 with `Stop-Process -Force` at 17:30:20 local time, waited 60 seconds, then started the same command again (pid 3368), `out-s6b.txt`:

```
[2026-12-31T12:01:23.955Z] Serving C:\rcsm-test\repo · Spawn mode: worktree · Max concurrent sessions: 32 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T12:01:25.810Z] Connected · https://claude.ai/code/session_01WvPCLGdPfho13pe9Z4UuLL?from=cli
```

**Record:**
- Same environment ID after the restart.
- In the first 30 seconds, only a **new** pre-created session (`session_01WvPCLGdPfho13pe9Z4UuLL`) connected. Session 1-2 and Session 2 were **not** listed as "Connected".
- Both worktrees survived the kill, still locked.
- **Owner:** opening the sessions on claude.ai after the restart showed: "Can't reach RAKA-LAPTOP-OLD. It may be asleep, offline, or on a network where Remote Control isn't available. If this session doesn't reconnect when the computer's back, reopen it there with Remote Control on." No new "Connected" line appeared in the log. **The restarted folder server does not bring back the sessions it served before the crash.**

### 6.3b Resume one session by ID

Stopped the restarted server (pid 3368). Started `claude remote-control --session-id session_01WvPCLJ5Xos7oDyG51GphYn` in `C:\rcsm-test\repo` (pid 19124), `out-s6c.txt`:

```
[2026-12-31T12:09:43.064Z] Serving C:\rcsm-test\repo · Spawn mode: single-session · Max concurrent sessions: 1 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T12:09:44.962Z] Connected · https://claude.ai/code/session_01WvPCLJuJvgrzimxTWsQeLS?from=cli
```

**Record:**
- `--session-id` runs a single-session server, so it can bring back only one session per process.
- **It connected a different session from the one asked for:** `…JuJvgrzimxTWsQeLS` instead of `…J5Xos7oDyG51GphYn`.
- **Owner:** **Session 2** came back online, so `…JuJvgrzimxTWsQeLS` is Session 2 and `…J5Xos7oDyG51GphYn` is Session 1-2. The "remember a word" part of 6.2 was not done, so recall was not tested that way.
- **Owner:** Session 2 remembered being asked to create `beta.txt`, and it said it was working in its worktree. **A session brought back by `--session-id` keeps its conversation and its worktree.**

### 6.4 Network offline (optional)

**Record:** skipped, because it would also cut off the agent running the test.

### 6.5 Worktrees left after stopping

Stopped pid 19124. No `claude remote-control` processes left running. `git worktree list`:

```
C:/rcsm-test/repo                                                       a3c26f5 [master]
C:/rcsm-test/repo/.claude/worktrees/bridge-cse_01WvPCLJ5Xos7oDyG51GphYn a3c26f5 [worktree-bridge-cse_01WvPCLJ5Xos7oDyG51GphYn] locked
C:/rcsm-test/repo/.claude/worktrees/bridge-cse_01WvPCLJuJvgrzimxTWsQeLS a3c26f5 [worktree-bridge-cse_01WvPCLJuJvgrzimxTWsQeLS] locked
```

**Record:** both session worktrees are left, still `locked`. The server removes a worktree only when its session completes, as with step 5's at 11:55. It does not remove worktrees when the server stops or is killed.

### What step 6 means for the folder-server design

- **A crash loses the sessions until each one is brought back.** Restarting the folder server keeps the environment ID but does not reconnect the sessions it served. claude.ai shows them as "Can't reach <computer>".
- **They can be brought back, one process each.** `--session-id <id>` brings back the conversation and the worktree, but in a single-session server. That conflicts with "one server per folder", and in this run it connected a different session from the one asked for. The service would need to keep its own list of session IDs, check which session actually connected, and decide how to serve several of them after a crash.
- **Worktree cleanup is partly done by the server**, on normal session completion. Worktrees of sessions cut off by a crash stay behind, locked, so the service must clean those up.
- **claude.ai can rename a session and change one session's permission mode.** So the service does not need its own form for these. The session name prefix flag had no visible effect on the names ("Session 1", "Session 2").

## 7. Bringing sessions back (follow-up)

### 7.2 Stopping without a terminal

**7.2.2 Empty standard input.** Started `claude remote-control --spawn worktree --remote-control-session-name-prefix home-pc-repo` with `-RedirectStandardInput C:\rcsm-test\empty.txt` (pid 28068):

```
[2026-12-31T12:34:33.995Z] Serving C:\rcsm-test\repo · Spawn mode: worktree · Max concurrent sessions: 32 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T12:34:35.872Z] Connected · https://claude.ai/code/session_01WvPCLKiS7JWCAjzEHKgVL3?from=cli
```

**Record:** with stdin closed, the server **keeps running** and works normally. Closing stdin does not stop it.

**7.2.3 Stop command in the help.** **Record:** `claude remote-control --help` lists no command, flag or signal for stopping a server.

**7.2.1 `taskkill /PID <id>` (without `/F`).** The owner started two sessions from claude.ai on pid 28068:

```
[2026-12-31T12:36:47.262Z] Connected · https://claude.ai/code/session_01WvPCLJQMPznnU2KgkFyPwj?from=cli
[2026-12-31T12:36:53.153Z] Connected · https://claude.ai/code/session_01WvPCLJeXS3a6fEsFjyL1YR?from=cli
```

Their worktrees held `red.txt` (`…JQMPznnU2KgkFyPwj`) and `blue.txt` (`…JeXS3a6fEsFjyL1YR`). `taskkill /PID 28068` reported `SUCCESS: Sent termination signal to the process with PID 28068.` The process was gone within 10 seconds. **It printed nothing on the way out:** there was none of the "Shutting down N active session…" text that Ctrl+C prints. Started the same command again (pid 14264) and watched for 60 seconds:

```
[2026-12-31T12:38:25.483Z] Serving C:\rcsm-test\repo · Spawn mode: worktree · Max concurrent sessions: 32 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T12:38:27.386Z] Connected · https://claude.ai/code/session_01WvPCLKiS7JWCAjzEHKgVL3?from=cli
```

**Record:**
- Only the pre-created session (`…KiS7JW`, the same one as before the stop) came back. The two sessions started from claude.ai were not listed as "Connected".
- `taskkill` without `/F` behaves like a crash for the sessions started from claude.ai.
- **Owner:** RED and BLUE both show "Can't reach" on claude.ai after the restart.

### 7.1 Clean stop with Ctrl+C, then start again

The owner started the server in their own PowerShell window (pid 10156, 18:10:54), then started GREEN and YELLOW from claude.ai. Terminal before Ctrl+C:

```
·✔︎· Connected · repo
    Capacity: 4/32 · New sessions will be created in an isolated worktree
    home-pc-repo-sunny-squid
    s1
    S3
    S4

Continue coding in the Claude mobile app or https://claude.ai/code?environment=env_01EQTq4tWbSjQnHQDNCmjoK6
Or ask Claude to work in this folder from your projects on claude.ai
space to show QR code · w to toggle spawn mode
```

Worktrees at that point (creation time, files, lock):

| Worktree | Created | File | Locked |
| :- | :- | :- | :- |
| `…J5Xos7oDyG51GphYn` (step 6, Session 1-2) | 17:24:43 | `alpha.txt` | no |
| `…JuJvgrzimxTWsQeLS` (step 6, Session 2) | 17:24:56 | `beta.txt` | no |
| `…JQMPznnU2KgkFyPwj` (7.2, RED) | 18:06:46 | `red.txt` | **yes** |
| `…JeXS3a6fEsFjyL1YR` (7.2, BLUE) | 18:06:52 | `blue.txt` | no |
| `…GUcpAhKBxMGDx8y5i` (7.1, GREEN) | 18:12:00 | `green.txt` | **yes** |
| `…JMjPdcuoDvdvnKoqn` (7.1, YELLOW) | 18:12:08 | `yellow.txt` | **yes** |

**Record:**
- The prefix **does** show in the terminal: the pre-created session is named `home-pc-repo-sunny-squid`.
- Capacity 4/32: the pre-created session, GREEN, YELLOW, and **RED, which reconnected**. The owner saw it as `s1` and confirmed that `s1` is RED. Its worktree is the only old one that is locked again. An old session came back to a server started in a terminal. It may have come back when it was opened on claude.ai.
- `locked` tracks which worktrees a running server is serving. Worktrees of sessions that are not served were unlocked, though all of them were locked after step 6 and 7.2.

The owner pressed Ctrl+C. Terminal:

```
[18:16:05] Shutting down 4 active sessions…
[18:16:06] kept worktree C:\rcsm-test\repo\.claude\worktrees\bridge-cse_01WvPCLJQMPznnU2KgkFyPwj · uncommitted changes
[18:16:06] kept worktree C:\rcsm-test\repo\.claude\worktrees\bridge-cse_01WvPCLGUcpAhKBxMGDx8y5i · uncommitted changes
[18:16:06] kept worktree C:\rcsm-test\repo\.claude\worktrees\bridge-cse_01WvPCLJMjPdcuoDvdvnKoqn · uncommitted changes
[18:16:06] Environment preserved. Restart `claude remote-control` to reconnect existing sessions.
```

**Record (stop):** Ctrl+C shuts down every session. It keeps each worktree that has uncommitted changes (RED, GREEN, YELLOW), and it says that a restart will reconnect the existing sessions. `Stop-Process` and `taskkill` printed none of this.

Started the same command again in the background (pid 28504), with stdin from an empty file, and watched for 60 seconds:

```
[2026-12-31T12:46:37.891Z] Serving C:\rcsm-test\repo · Spawn mode: worktree · Max concurrent sessions: 32 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T12:46:41.229Z] Connected · https://claude.ai/code/session_01WvPCLJeXS3a6fEsFjyL1YR?from=cli
[2026-12-31T12:46:42.728Z] Connected · https://claude.ai/code/session_01WvPCLKiS7JWCAjzEHKgVL3?from=cli
```

**Record (restart):**
- **GREEN, YELLOW and RED, which the Ctrl+C stop had just shut down, were not listed as "Connected"**, despite the "reconnect existing sessions" message. Their worktrees are no longer locked.
- What did connect was BLUE (`…JeXS3a`), which the stopped server had not been serving, and the pre-created session `…KiS7JW`. Only BLUE's worktree is locked.
- **Owner:** opening GREEN and YELLOW on claude.ai brought both back online, **each remembering its word**. The log, as they were opened:
  ```
  [2026-12-31T12:49:08.995Z] Connected · https://claude.ai/code/session_01WvPCLJQMPznnU2KgkFyPwj?from=cli
  [2026-12-31T12:49:11.662Z] Connected · https://claude.ai/code/session_01WvPCLGUcpAhKBxMGDx8y5i?from=cli
  [2026-12-31T12:49:13.956Z] Connected · https://claude.ai/code/session_01WvPCLJMjPdcuoDvdvnKoqn?from=cli
  ```
  RED, GREEN and YELLOW all reconnected within 5 seconds, and their worktrees are locked again.
- **After a clean stop, sessions come back when they are opened, not when the server starts.** A restarted server reconnects a session as soon as someone opens it on claude.ai. BLUE, at 12:46:41, was probably the same: an open page reconnecting. RED, cut off by `taskkill` in 7.2, also came back this way in 7.1 (`s1`). This differs from step 6, where after a `Stop-Process -Force` the opened sessions showed "Can't reach". 7.3 retests the crash case.
- **Owner:** all 4 sessions (RED, BLUE, GREEN, YELLOW) online on claude.ai, each remembering its word.

### 7.3 After a crash

Killed the folder server (pid 28504) with `Stop-Process -Force` at 18:21:25, while RED, BLUE, GREEN and YELLOW were online. Started the folder server again 30 seconds later (pid 1872):

```
[2026-12-31T12:52:04.260Z] Serving C:\rcsm-test\repo · Spawn mode: worktree · Max concurrent sessions: 32 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T12:52:06.041Z] Connected · https://claude.ai/code/session_01WvPCLKiS7JWCAjzEHKgVL3?from=cli
```

**Record:** only the pre-created session connected. **After a crash, the four worktrees stay `locked`** although nothing serves them, so a lock is not proof that a session is live.

**7.3.3 `--session-id` inside the session's worktree, while the folder server runs.** YELLOW, from `C:\rcsm-test\repo\.claude\worktrees\bridge-cse_01WvPCLJMjPdcuoDvdvnKoqn` (pid 20692):

```
[2026-12-31T12:52:45.354Z] Serving C:\rcsm-test\repo\.claude\worktrees\bridge-cse_01WvPCLJMjPdcuoDvdvnKoqn · Spawn mode: single-session · Max concurrent sessions: 1 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T12:52:47.189Z] Connected · https://claude.ai/code/session_01WvPCLJMjPdcuoDvdvnKoqn?from=cli
```

**Record:** it started alongside the folder server, was not refused, and connected **the session that was asked for**, in the same environment.

**7.3.4 `--session-id` in the main folder, while the folder server runs.** RED, from `C:\rcsm-test\repo`:

```
Error: Environment env_01EQTq4tWbSjQnHQDNCmjoK6 is already being served by another `claude remote-control` instance (pid 1872) in C:\rcsm-test\repo. Use that terminal, or stop it first.
```

**Record:** refused. A `--session-id` server can run alongside the folder server only from the session's own worktree.
- **Owner (after 7.3.3 for YELLOW):** only YELLOW is online. **GREEN, merely opened on claude.ai, stays offline after a crash**, unlike after a clean stop in 7.1.

**7.3.3, second session.** GREEN, `--session-id session_01WvPCLGUcpAhKBxMGDx8y5i` from its own worktree `…\bridge-cse_01WvPCLGUcpAhKBxMGDx8y5i` (pid 17684):

```
[2026-12-31T12:55:06.054Z] Serving C:\rcsm-test\repo\.claude\worktrees\bridge-cse_01WvPCLGUcpAhKBxMGDx8y5i · Spawn mode: single-session · Max concurrent sessions: 1 · Environment ID: env_01EQTq4tWbSjQnHQDNCmjoK6
[2026-12-31T12:55:07.901Z] Connected · https://claude.ai/code/session_01WvPCLJeXS3a6fEsFjyL1YR?from=cli
```

**Record:** **it connected BLUE (`…JeXS3a`), not GREEN**, from inside GREEN's worktree. So `--session-id` connected the wrong session in 2 of 3 tries: 6.3b, and now this one.
- **Owner:** BLUE, asked for its folder, answered that its working directory is `C:\rcsm-test\repo\.claude\worktrees\bridge-cse_01WvPCLGUcpAhKBxMGDx8y5i` (GREEN's worktree), with `green.txt` and `readme.txt` in it. It said `blue.txt` was in a different worktree and that "the session has since moved to this one". **The wrong session ran in another session's worktree**, where it could change that session's files. I stopped it (pid 17684). GREEN's worktree had no new changes.
- BLUE also said its memory "now also holds YELLOW and GREEN alongside BLUE", words it had not saved itself. **Claude's memory seems to be shared by all sessions of the folder and its worktrees**, so one session can read what another saved.

**7.3.4 `--session-id` in the main folder, with the folder server stopped.** Run once per ID, 20 seconds each, then stopped:

| Asked for | Connected |
| :- | :- |
| RED `session_01WvPCLJQMPznnU2KgkFyPwj` | `session_01WvPCLJQMPznnU2KgkFyPwj` ✔ |
| BLUE `session_01WvPCLJeXS3a6fEsFjyL1YR` | `session_01WvPCLJeXS3a6fEsFjyL1YR` ✔ |

**Record:** both right this time. Overall, `--session-id` connected the asked-for session in 3 of 5 tries (YELLOW, RED, BLUE) and a different one in 2 (6.3b and GREEN in 7.3.3). The cause was not found. The service cannot trust `--session-id`. It must read the "Connected" line, and stop the process at once if the ID is wrong.

### 7.4 Session names

Server started with `--spawn worktree --remote-control-session-name-prefix home-pc-repo --name rcsm-test-name` (pid 31256). The owner's claude.ai session list:

```
repo
  home-pc-repo-sunny-squid   Updated now     · RAKA-LAPTOP-OLD
  S2                         Updated 7m ago  · RAKA-LAPTOP-OLD
  S4                         Updated 20m ago · RAKA-LAPTOP-OLD
  S3                         Updated 20m ago · RAKA-LAPTOP-OLD
  s1                         Updated 26m ago · RAKA-LAPTOP-OLD
```

**Record (owner):**
- **The prefix shows only in the pre-created session's name:** `home-pc-repo-sunny-squid`, the prefix plus two random words. Sessions started from claude.ai do not use it.
- **`--name rcsm-test-name` shows nowhere** in worktree mode.
- The sessions are grouped under the folder's name (`repo`), and each row shows the computer name (`RAKA-LAPTOP-OLD`). claude.ai shows no environment name.
- `s1`, `S2`, `S3`, `S4` are names the owner gave on claude.ai.
- The pre-created session (`…KiS7JW`) also runs in its own worktree, `bridge-cse_01WvPCLKiS7JWCAjzEHKgVL3`, though the help says it "stays in cwd".

Log of that server: the pre-created session first attached to BLUE (12:58:24), then to `…KiS7JW` (13:01:28). RED, GREEN and YELLOW reconnected at 13:01:56 to 13:02:03 as they were opened. **GREEN came back by being opened**, which had failed 7 minutes earlier, right after the crash. Stopped pid 31256. No servers left running. Eight worktrees remain, five of them locked.

### What step 7 means for the design

- **Opening a session on claude.ai brings it back while a folder server runs,** with its conversation and worktree. That worked after Ctrl+C, after `taskkill`, and, with a delay, after a crash. Right after a crash it can fail for some minutes. The service does not need to resume sessions itself in the normal case.
- **The service cannot stop a server cleanly.** It has no terminal for Ctrl+C. `taskkill` without `/F` and `Stop-Process` gave no clean shutdown, and the help offers no stop command. Closing stdin does not stop it either.
- **`--session-id` is not reliable:** it connected the wrong session in 2 of 5 tries, once inside another session's worktree. If the service uses it, it must check the "Connected" ID and stop a wrong one at once. It works alongside the folder server only from the session's own worktree.
- **Worktree locks are not a live signal after a crash,** because stale locks stay.
- **Claude's memory is shared** by all sessions of a folder and its worktrees.
- **Names:** use claude.ai's rename. The prefix flag names only the pre-created session, and `--name` has no effect in worktree mode.

## Finding that may change the requirements: claude.ai can start sessions itself

**What we found:** one `claude remote-control` server in a trusted folder lets claude.ai or the Claude app start any number of new sessions in that folder. No extra command runs per session.

- The server must run in `same-dir` (the default) or `worktree` mode. `--spawn session` allows only one session.
- The limit is 32 sessions by default, set with `--capacity N`.
- Only one server can run per folder. If it stops, every session in that folder goes offline, and no new ones can start until it runs again.
- The server's `--settings` and `--permission-mode` apply to every new session it starts, including sessions started from claude.ai. So the INV-8 deny list still reaches them.
- In worktree mode, each session gets its own worktree, which matches **Use a Git worktree**. Worktrees stay behind after the server stops.
- New sessions are started at `https://claude.ai/code?environment=<env id>`. The server prints the environment ID when it starts.
- Tested: worktree mode, two sessions (step 5). Not tested: `same-dir` mode, or more than two sessions.

**Why it matters:** the PRD has the service's own console start each session (scope, UJ-2, E02) and leans toward one `--spawn session` process per session (OQ-1). If claude.ai can start sessions, the service may not need to:

- **OQ-1** can change from "one process per session" to "one server per work folder". The service would keep that server running, trusted and given the deny list, and claude.ai would handle starting sessions.
- **UJ-2 and the console's Start form** could shrink to a link to the folder's environment on claude.ai, or go away.
- **What is lost:** stopping or deleting one session alone (OQ-1 already notes this). A per-session permission mode and name chosen on the service's form (the OQ-6 decision). And the service's own list of each session and its worktree, which a worktree cleanup needs.

**For the PM and architect:** decide whether the service becomes a folder-server keeper (start, keep alive, deny list, worktree cleanup) and leaves session creation to claude.ai.

## Finding that may change the requirements: trusting a folder the first time

**What we found:**

- A server started with no terminal in an untrusted folder exits at once. stderr says: `Error: Workspace not trusted. Please run claude in <folder> first to review and accept the workspace trust dialog.` The help gives the same advice ("with no terminal to ask on, run `claude` there once first").
- Trust is recorded per path in `%USERPROFILE%\.claude.json`, under `projects["<path>"].hasTrustDialogAccepted = true`. The test folder has two entries, `C:/rcsm-test/repo` and `c:/rcsm-test/repo`, that differ only in case, so Windows PowerShell's `ConvertFrom-Json` cannot read the file.
- **Trust is inherited by subfolders.** `C:\rcsm-test\repo\sub` was never trusted, yet a no-terminal server started there at once. It got a new session and environment (`env_01KXNasuo7d3zbkmq9rGvQBu`).
- Worktrees made under a trusted folder (step 5) needed no trust of their own.

**Options for the service:**

| Option | How | Consequences |
| :- | :- | :- |
| A. Trust a parent folder once, by hand | At install, the owner runs `claude` in the folder that holds all work folders (for example `D:\dev`) and answers Yes | One manual step, then every work folder and worktree under it starts with no terminal. **But every folder under it is trusted from then on, including repos cloned later.** Their hooks, MCP servers and settings run without asking. |
| B. Trust each folder by hand, and detect "not trusted" | The service spots the "Workspace not trusted" error on stderr, marks the folder "not trusted" in the console, and shows the command to run (this answers OQ-5) | Safest per folder. Adding a folder needs a visit to the machine, or a remote desktop or SSH session. |
| C. A terminal in the web console | The console opens a live terminal on the machine, so the owner can answer the trust prompt from the phone | **A shell on the machine, reachable from the internet.** That is the largest attack surface of all the options, and needs strong login, a PTY library for each OS, and audit. It also adds a feature far beyond trust. Not recommended for trust alone. |
| D. The service writes the trust entry | The service sets `hasTrustDialogAccepted` in `.claude.json` when a folder is added | No manual step, but it **skips a safety check without the owner seeing it**. It also depends on an undocumented file format that can change in any update, and on case-variant duplicate keys. A wrong write could damage the Claude config. Needs the owner's explicit decision. |

**Suggested direction for the PM and architect:** A or B. Make B the default, and document A as an opt-in for one parent folder that only holds the owner's own repos. Keep C and D out unless a later need justifies their risk.

**Requirements this touches:** OQ-5 (folder trust), the "add a folder" journey and E03 (install), which would gain the manual trust step. If C were chosen, E02 would need a terminal feature and its security review.

## Surprises

- After a clean stop, and later after a crash, sessions reconnect when they are opened on claude.ai, not when the server starts. Ctrl+C's "reconnect existing sessions" does not happen at start.
- `--session-id` once ran a session (BLUE) inside another session's worktree (GREEN's).
- Claude's memory is shared across a folder's sessions: BLUE could read words that GREEN and YELLOW saved.
- `--name` has no effect in worktree mode, and the name prefix names only the pre-created session.
- Restarting a folder server after a crash does not bring back its sessions. `--session-id` brings back one session per process, and in step 6 it connected a different session from the one asked for.
- The server removes a session's worktree when the session completes, but not when the server is stopped or killed.
- The deny rule form in the test plan (`//C:/...`) does nothing on Windows and gives no warning. `//c/...` works.
- A permission deny rule is not a sandbox. In one-shot runs and over Remote Control alike, a script run through the shell read the denied file. The runtime folder needs protection at the OS level, such as a separate Windows account or NTFS permissions, not only a settings rule.
- `--spawn session --name <new name>` in a folder that already had a session reattached to that session (`rcsm-test-1`) every time, and the new name was ignored. In the help, reattaching is described only for `--continue` and `--session-id`.
- One folder allows only one Remote Control server. The way to run many sessions is one server in `same-dir` or `worktree` mode (up to 32 by default), not many `--spawn session` servers.
- Worktrees made by worktree mode stay behind, locked, after the server stops.
- `--settings` is read once at start, and the help says to keep that file where sessions can't write it.
- Only the trust prompt appeared. There was never an "Enable Remote Control?" prompt.
- A Remote Control session could not send a file to the phone, because `SendUserFile` was switched off in that session.
