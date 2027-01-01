---
title: "Claude Remote Session Manager — Architecture Spine"
template: arch-spine
version: 1.0.0
status: draft
created: "2026-12-31"
updated: "2026-12-31"
sources:
  - "../prd-remote-session-manager/prd-remote-session-manager.md (revision 2)"
  - "../prd-remote-session-manager/hands-on-results.md (steps 1 to 7, Windows, Claude Code 2.1.358)"
  - "https://github.com/rakhitha-karunarathne/cursor-agent-helper (docs/ARCHITECTURE.md, docs/DECISIONS.md, src/)"
  - "https://code.claude.com/docs/en/remote-control"
  - "https://code.claude.com/docs/en/sandboxing"
---

# Claude Remote Session Manager — Architecture Spine

## Table of Contents

- [Context and inherited invariants](#context-and-inherited-invariants): PRD links, OKR bounds, what the tests proved
- [Coupling radar](#coupling-radar): what crosses epics
- [Design paradigm and boundaries](#design-paradigm-and-boundaries): one supervisor process, modules, dependency direction
- [Invariants and decisions](#invariants-and-decisions): AD-1 to AD-12
- [Consistency conventions](#consistency-conventions): names, files, logs, errors
- [Stack](#stack): adopted from cursor-agent-helper
- [Structural seed and operations](#structural-seed-and-operations): runtime layout, accounts, install, entities
- [Contract index](#contract-index): CLI log lines, folder JSON, HTTP API
- [Capability map](#capability-map): epics to modules
- [Explicitly deferred decisions](#explicitly-deferred-decisions): what waits for each epic
- [Open questions](#open-questions): for Rakhitha

## Context and inherited invariants

This spine builds on the [initiative PRD](../prd-remote-session-manager/prd-remote-session-manager.md) and the [hands-on test results](../prd-remote-session-manager/hands-on-results.md). It is brownfield: it ports [cursor-agent-helper](https://github.com/rakhitha-karunarathne/cursor-agent-helper) and ratifies its conventions.

**OKR bounds the decisions must clear**

| OKR | Passable | Good |
| :- | :- | :- |
| Folder ready (OKR-1) | ≤ 60 s | ≤ 20 s |
| Sessions come back when opened, within 10 min (OKR-2) | 90% | 100% |
| Same on both systems (OKR-3) | Windows 100%, Linux runs | Both 100% |

**Invariants every decision keeps:** folders are local only (INV-1), servers only in listed folders (INV-2), console needs login (INV-3), no API-key login (INV-4), no secrets in state (INV-5), cleanup keeps the work folder (INV-6), service stop stops servers (INV-7), runtime folder closed to sessions by deny list (INV-8) and by the OS (INV-18), development stays open (INV-9), runtime folder outside work folders (INV-10), internet-access rules (INV-11 to INV-13), servers come back after restart (INV-14), crashed servers restart (INV-15), trust stays the owner's step (INV-16), unsaved work kept (INV-17).

**What the hands-on test proved about `claude remote-control` (2.1.358, Windows)**

| Fact | Step | Used by |
| :- | :- | :- |
| One server per folder; a second is refused, and lingers for about 66 s before it exits | 5 | AD-2 |
| `--spawn worktree` serves up to 32 sessions, each in `.claude/worktrees/bridge-cse_<id>` on branch `worktree-bridge-cse_<id>` | 5, 6 | AD-2, AD-7 |
| The environment ID belongs to the folder and survives restarts | 6, 7 | AD-6 |
| Log lines with no terminal: `Serving … Environment ID: env_…`, `Connected · <session URL>`, `Session disconnected · session_…`, `Session completed … cse_…`, `removed worktree <path>` | 2, 6 | AD-5 |
| No clean stop without a terminal: `taskkill` without `/F`, `Stop-Process`, closing stdin and the help all give no clean shutdown | 7.2 | AD-4 |
| After any stop, a restarted server brings a session back when someone opens it on claude.ai; right after a hard kill, this can fail for a few minutes | 7.1, 7.3 | AD-4 |
| `--session-id` connected the wrong session in 2 of 5 tries, once inside another session's worktree | 6.3b, 7.3 | AD-8 |
| Untrusted folder: exits at once, stderr `Workspace not trusted`; trust is inherited by subfolders and worktrees | 3 | AD-9 |
| Deny rules need the `//c/...` form on Windows, and a script run through the shell gets around them | 4 | AD-10, AD-11 |
| Stale `locked` worktrees remain after a crash, so a lock is not a live signal | 7.3 | AD-7 |
| `--name` has no effect in worktree mode; the name prefix names only the pre-created session; claude.ai renames sessions | 7.4 | AD-3 |

**Settled with the PRD:** the test shows sessions come back when they are opened on claude.ai, not by themselves (AD-4, AD-8). Rakhitha agreed to reword OKR-2 to "back online when opened, within 10 minutes of the server restarting", and the PRD now says so.

## Coupling radar

| Signal from the PRD's saved notes | Crosses | Settled by |
| :- | :- | :- |
| Session record (ID, folder, worktree, last seen) learned from server logs | E01 writes, E02 reads | AD-5, AD-6 |
| Runtime folder blocked for sessions only at run time, written as the last install step | E01 passes the settings file, E03 writes it and sets OS permissions | AD-10, AD-11 |
| Unsaved-work check before deleting a worktree | E01 checks, E02 shows and asks | AD-7 |
| Permission mode and worktree choice per work folder | Folder JSON read by E01, shown by E02 | AD-3 |
| Console login and internet access | E02, E03 (tunnel or certificate) | AD-12 |
| Restart after crash, outage or reboot | E01 supervisor, E03 service manager | AD-4 |

## Design paradigm and boundaries

**Paradigm:** one supervisor process (the cursor-agent-helper shape): a file-watching reconciler that keeps the running folder servers equal to the enabled work-folder files, plus an embedded HTTP console over the same state. No database, no message queue, no meta-agent.

| Module | Package (from cursor-agent-helper) | Owns |
| :- | :- | :- |
| Config | `ConfigLoader`, `ConfigWatcher`, `WorkerConfig` → `FolderConfig` | Reading and watching `config/folders/*.json`; the global settings file |
| Reconciler | `WorkerOrchestrator` → `FolderOrchestrator` | Desired ↔ running; restart with back-off; "not trusted" state |
| Process | `ProcessController`, `OsSupport` | Building the `claude remote-control` command, environment, the agent account, stopping process trees |
| Server log reader | new `ServerLogReader` | Parsing the CLI's log lines into session events (the only class that knows their text) |
| State | `StateStore`, `WorkerLayout` → `FolderLayout` | `state/<folder>/server.json`, `sessions.json`, logs; `state/index.json` |
| Worktrees | new `WorktreeService` | Listing `.claude/worktrees/bridge-*`, unsaved-work check, delete |
| Logs | `LogRotator` | Rotating server logs (10 MB, 30 days) |
| Console | `admin.*` (`AdminHttpServer`, `AdminApi`, `AdminAuthStore`, `AdminJwt`, `Totp`, `PasswordHasher`) | Login, two-factor codes, the HTTP API, static UI |

```mermaid
flowchart TD
  UI[Console UI and API] --> ORC[Reconciler]
  UI --> WT[Worktrees]
  UI --> ST[State]
  CFG[Config] --> ORC
  ORC --> PC[Process]
  ORC --> LR[Server log reader]
  LR --> ST
  ORC --> ST
  WT --> ST
  PC --> CLI[claude remote-control]
  WT --> GIT[git]
```

Dependencies point down only: nothing below the console knows about HTTP, and only `ServerLogReader` knows the CLI's log text.

**Telemetry for the OKRs:** the service logs `folder.start`, `server.connected` (first "Connected" line) and `server.exit` with timestamps to `state/<folder>/service.log`, so OKR-1 is the gap between `folder.start` and `server.connected`. OKR-2 is read from the session record's `last_connected` after a restart drill.

## Invariants and decisions

### AD-1 — Port cursor-agent-helper, Java service [ADOPTED]
- **Binds:** all
- **Prevents:** a rewrite in another stack, and two diverging copies of the same supervisor code.
- **Rule:** Start from cursor-agent-helper's code, build and tests. Rename the worker concepts to folder concepts. Keep its file-based config and state, log rotation, service scripts and console authentication.
- **Why:** Rakhitha asked to reuse it, and most of it is not specific to Cursor.

### AD-2 — One folder server per enabled work folder
- **Binds:** E01, E02
- **Prevents:** a second server in a folder (refused by the CLI), and per-session processes the console would have to track.
- **Rule:** The reconciler runs exactly one `claude remote-control` process per enabled work folder, with the work folder as its working directory. Sessions are started only from claude.ai or the Claude app.
- **Why:** Rakhitha chose this after test step 5; it is how Claude Code serves many sessions.

### AD-3 — Fixed command line, built from the folder file
- **Binds:** E01, E03
- **Prevents:** flags that break server mode (global `claude` flags stop it from starting), and per-session settings the console cannot honor.
- **Rule:** The command is `claude remote-control --spawn <worktree|same-dir> --capacity <n> --permission-mode <mode> --settings <runtime>/agent/session-settings.json --remote-control-session-name-prefix <prefix>-<folder>`. `--spawn` comes from the folder's `worktree` setting (default `true` → `worktree`). `--permission-mode` and `--capacity` come from the folder file, else the global settings. No `--name`, because it has no effect in worktree mode. Standard input is an empty stream; standard output and error go to the folder's server log.
- **Why:** test step 7.4 showed `--name` is ignored and the prefix names only the pre-created session; claude.ai handles names and per-session permission mode.

### AD-4 — Restart on exit; no clean stop
- **Binds:** E01, E03
- **Prevents:** waiting for a clean shutdown that the CLI does not offer without a terminal, and restart loops on a folder that cannot start.
- **Rule:** Stop means killing the server's process tree (`taskkill /T /F` on Windows, `destroy` then `destroyForcibly` on Linux), as cursor-agent-helper does. WHEN a folder server exits without a stop request, the reconciler shall start it again after 5 s, doubling to at most 5 min, and reset the delay after 10 min of running. On service start, the reconciler starts every enabled folder's server (INV-14). Sessions come back when they are opened on claude.ai; the console's session links do this.
- **Why:** test step 7.2 found no clean stop without a terminal; steps 7.1 and 7.3 showed opening a session brings it back to a running server. The network-outage exit (about 10 min, from the docs) is covered by the same restart.

### AD-5 — The server log is the source of session events
- **Binds:** E01, E02
- **Prevents:** reading Claude Code's private files, and two modules that each guess at the CLI's output.
- **Rule:** `ServerLogReader` tails each folder's server log and turns these lines into events: `Serving … Environment ID: <env>` → server environment; `Connected · https://claude.ai/code/<session_id>?…` → session online; `Session disconnected · <session_id>` → session offline; `Session completed … cse_<id>` → session completed; `removed worktree <path>` → worktree removed; `Workspace not trusted` on standard error → not trusted (AD-9). Unknown lines are kept in the log and ignored. A test replays the logs recorded in the hands-on results.
- **Why:** the CLI has no API for this, and the log lines were stable across every test.

### AD-6 — The service keeps its own session record
- **Binds:** E01, E02
- **Prevents:** losing the list of sessions when a server restarts, and showing sessions from claude.ai that this service did not serve.
- **Rule:** `state/<folder>/sessions.json` holds one entry per session ID: `session_id`, `worktree` (derived: `bridge-cse_<id>` for `session_<id>`), `first_seen`, `last_connected`, `last_disconnected`, `state` (`online`, `offline`, `completed`). The link is `https://claude.ai/code/<session_id>`. The **New session** link is `https://claude.ai/code?environment=<env>`. Entries whose session completed and whose worktree is gone are removed after 7 days.
- **Why:** Rakhitha accepted that the service tracks each session; claude.ai stays the source of the conversation.

### AD-7 — Worktree cleanup is the owner's choice, with Git's own checks
- **Binds:** E01, E02
- **Prevents:** deleting a worktree that a running server serves, or that holds unsaved work (INV-17), and trusting stale locks.
- **Rule:** `WorktreeService` lists `git worktree list --porcelain` entries under `<folder>/.claude/worktrees/bridge-cse_*`. A worktree is "in use" when its session is `online` in the session record, not when Git shows it `locked`. A worktree has "unsaved work" when `git status --porcelain` in it is not empty, or its branch has commits that no other branch contains. Delete is refused while in use. Delete runs `git worktree unlock`, `git worktree remove` (with `--force` only for "delete anyway"), then `git branch -D worktree-bridge-cse_<id>`. No other path in the work folder is touched (INV-6).
- **Why:** test steps 6 and 7 showed locks stay after a crash, and that the CLI itself removes a worktree only when its session completes.

### AD-8 — No automatic `--session-id` recovery
- **Binds:** E01
- **Prevents:** a session running in another session's worktree, where it can change that session's files (seen in test step 7.3).
- **Rule:** The service shall not run `claude remote-control --session-id` by itself. Recovery is AD-4: restart the folder server and let claude.ai reconnect a session when it is opened.
- **Why:** `--session-id` connected the wrong session in 2 of 5 tries, and the cause is unknown. Revisit when a Claude Code release fixes it (see [Explicitly deferred decisions](#explicitly-deferred-decisions)).

### AD-9 — "Not trusted" is a state, not a retry
- **Binds:** E01, E02, E03
- **Prevents:** a restart loop on an untrusted folder, and the service writing Claude Code's trust record (INV-16).
- **Rule:** IF a folder server writes `Workspace not trusted` to standard error, THEN the reconciler shall set the folder to `not_trusted`, stop retrying, and keep it there until the folder file changes or the owner chooses **Start**. The console shows the command to run on the machine: `claude` in that folder, as the agent account (AD-11). E03's install guide also offers trusting one parent folder that holds only the owner's own repositories, with its risk stated.
- **Why:** test step 3; Rakhitha's results suggested this direction.

### AD-10 — Deny list in a settings file the sessions cannot change
- **Binds:** E01, E03
- **Prevents:** sessions reading or changing the runtime folder through Claude's file tools and simple shell commands (INV-8), and development sessions being blocked (INV-9).
- **Rule:** E03's install writes `<runtime>/agent/session-settings.json` as its last step, with `Read(<path>/**)` and `Edit(<path>/**)` deny rules for the runtime folder. On Windows, the path uses the `//c/...` form (lower-case drive letter, no colon). The repository's own `.claude/` never contains these rules. The service passes the file with `--settings` (AD-3) and refuses to start a folder server if the file is missing.
- **Why:** test step 4. The CLI reads `--settings` once at start, and its help says to keep the file where sessions cannot write it, which AD-11 provides.

### AD-11 — Folder servers run as a separate agent account [chosen by Rakhitha, 2026-12-31]
- **Binds:** E01, E03
- **Prevents:** a script run by a session reading or changing the runtime folder (INV-18), which the deny list alone does not stop.
- **Rule:** The folder servers run under a dedicated OS account, `rcsm-agent`, that holds its own claude.ai login and has Modify rights on the work folders. The service is two processes of the same jar [two services chosen by Rakhitha, 2027-01-01]:
  - The **keeper** (`--role keeper`) runs as `rcsm-agent`. It reads `config/` and `agent/` (read only for `rcsm-agent`), writes `state/`, starts the folder servers as itself, runs Git, and answers the console over a local socket.
  - The **console** (`--role console`) runs as the service account. It keeps `admin/` (console login secrets), which `rcsm-agent` cannot read, and sends folder requests to the keeper over the socket.
  - Both OSes use this shape, each process as its own service (NSSM on Windows, systemd on Linux), so no account switching is needed: no `runuser`, no `CreateProcessWithLogonW`, and no agent password held by the service. Windows' service manager keeps the password for the keeper's account.
  - `--role all` (the default) runs both in one process, for development and single-account machines.
  - The owner's own account is unchanged, so their development sessions keep full access (INV-9).
- **Accepted risk:** sessions run as `rcsm-agent`, the keeper's account, so a session could reach the socket or `state/`. It could then start or stop servers or delete worktrees of listed folders. It cannot add folders, change the deny list or read the console's secrets.
- **Why:** Claude Code's Bash sandbox does not run on native Windows and is not a security boundary (sandboxing docs); an OS account is. **E03 starts with a spike** that proves `claude remote-control` runs from an NSSM service logged on as `rcsm-agent`, with that account's claude.ai login (see OQ-A).

### AD-12 — Console: localhost by default, Cloudflare Tunnel for the internet
- **Binds:** E02, E03
- **Prevents:** an open port with a certificate to manage, and requests from outside the machine without HTTPS (INV-12).
- **Rule:** The console listens on `127.0.0.1:7400` (cursor-agent-helper's default). Internet access goes through Cloudflare Tunnel, which gives HTTPS with no open port; E03 documents its setup. The console treats a request as "from outside the machine" when it carries the tunnel's `Cf-Connecting-IP` header or does not come from the loopback address, and then applies INV-11 to INV-13 to it.
- **Why:** this settles OQ-8 with the smaller attack surface. Serving HTTPS directly stays possible later (see deferred decisions).

## Consistency conventions

| Concern | Convention |
| :- | :- |
| Folder name | The JSON file name without `.json`; lower-case letters, digits and `-` only; the service rejects other names |
| Folder file | `config/folders/<name>.json`: `path`, `enabled`, `worktree` (default `true`), `permission_mode`, `capacity`; snake_case keys, unknown keys ignored |
| Global settings | `config/settings.json`: `session_name_prefix`, `default_permission_mode`, `default_capacity` (32), `agent_account` |
| Session ID | As the CLI writes it, `session_<id>`; the worktree suffix is `cse_<id>` |
| Times | ISO-8601 UTC in state files and logs |
| State files | Written by the service only; whole-file replace (write then rename); no secrets (INV-5) |
| Logs | `state/<folder>/server.log` (the CLI's output), `state/<folder>/service.log` (the service's events); rotation as in cursor-agent-helper |
| API errors | JSON `{ "error": "<code>", "message": "<text>" }` with the matching HTTP status, as in cursor-agent-helper's `AdminApi` |
| CLI text | Only `ServerLogReader` and `ProcessController` contain CLI flags or log text |
| Paths on Windows | Normalized with `toRealPath()` before comparing (INV-10); deny rules use the `//c/...` form |

## Stack

| Name | Version |
| :- | :- |
| Java (JDK) | 21 [ADOPTED] |
| Maven | 3.9+ [ADOPTED] |
| Jackson databind and jsr310 | 2.18.3 [ADOPTED] |
| JUnit Jupiter | 5.12.2 [ADOPTED] |
| HTTP server | JDK built-in `com.sun.net.httpserver` [ADOPTED] |
| Windows service manager | NSSM [ADOPTED] |
| Linux service manager | systemd [ADOPTED] |
| Claude Code CLI | 2.1.358 tested; the service logs the version at start and warns below it |
| Git | on the agent account's PATH (cursor-agent-helper's `ensureGitOnPath`) |
| Windows process launch as another account | JNA, for `CreateProcessWithLogonW` (new dependency; only if the E03 spike picks it) |

All adopted versions come from cursor-agent-helper's `pom.xml`; this spine does not upgrade them.

## Structural seed and operations

**Runtime layout** (after `mvn package`, as in cursor-agent-helper)

```
runtime/
├── executable/            # shaded jar
├── service/               # .cmd, .sh, systemd unit
├── config/
│   ├── settings.json
│   └── folders/<name>.json
├── admin/admin-auth.json  # console login and two-factor devices
├── agent/session-settings.json   # deny list (AD-10), written last at install
└── state/
    ├── index.json
    └── <name>/{server.json, sessions.json, server.log, service.log}
```

**Accounts and permissions (AD-11)**

| Account | Runs | Can reach |
| :- | :- | :- |
| Service account | The service (NSSM or systemd) | Runtime folder; starts processes as `rcsm-agent` |
| `rcsm-agent` | Every folder server and session | Work folders (Modify); its own claude.ai login; **not** the runtime folder |
| Owner | Development, and the one-time `claude` login and trust as `rcsm-agent` | Everything, as today |

**Install order (E03):** create `rcsm-agent`; log in to claude.ai as it once (`claude` then `/login`); grant it the work folders; install the service; set the runtime folder's permissions; write `agent/session-settings.json` last (AD-10).

**Operational envelope**
- Restart back-off: 5 s doubling to 5 min (AD-4), which keeps OKR-1's 20 s at service start.
- Capacity: 32 sessions per folder by default (the CLI's own limit).
- No metered cost in the service; Claude usage is the owner's subscription.
- Pre-ship gate: the mock `claude` replays the recorded log lines in automated tests (OKR-3), and each release runs the hands-on restart drill on Windows (OKR-2).

**Core entities**

```mermaid
erDiagram
  WORK_FOLDER ||--o| FOLDER_SERVER : "runs at most one"
  FOLDER_SERVER ||--o{ SESSION : serves
  SESSION ||--o| WORKTREE : "uses (worktree mode)"
  CONSOLE_USER ||--o{ TOTP_DEVICE : enrolls
```

## Contract index

| Contract | Status | Owning epic | Canonical path |
| :- | :- | :- | :- |
| Folder file and global settings | Settled here (conventions) | E01 | `docs/CONFIG.md` (to write in E01) |
| CLI log lines → session events | Settled here (AD-5), with recorded samples | E01 | `src/test/resources/cli-logs/` (to add in E01) |
| Console HTTP API (folders, sessions, worktrees, auth) | To define | E02 | `_bmad-output/arch-epic-console/` (E02's `arch-epic`) |
| Runtime-folder deny list and permissions | Settled here (AD-10, AD-11) | E03 | install scripts in `service/` |

## Capability map

| Capability or epic | Modules | Governing decisions |
| :- | :- | :- |
| Work-folder list (CAP-1), E01 | Config | AD-3, conventions |
| Folder servers (CAP-2), E01 | Reconciler, Process, Server log reader, State | AD-2, AD-3, AD-4, AD-5, AD-6 |
| Recovery (CAP-3), E01 | Reconciler | AD-4, AD-8, AD-9 |
| Worktree cleanup (CAP-4), E01 and E02 | Worktrees, Console | AD-7 |
| Web console (CAP-5), E02 | Console | AD-12, cursor-agent-helper auth |
| Install and tests (CAP-6), E03 | `service/`, mock `claude` | AD-10, AD-11, AD-12 |

## Explicitly deferred decisions

| Deferred | Owner | Revisit when |
| :- | :- | :- |
| Console HTTP API payloads and screens | E02 (`arch-epic`, and `ux-quick` if wanted) | E02 starts |
| A **Bring back** button that runs `--session-id` in a session's worktree, with the check that the right session connected | E01 follow-up | A Claude Code release fixes the wrong-session behavior, or reopening proves not enough |
| Serving HTTPS directly instead of Cloudflare Tunnel | E03 | The owner cannot use Cloudflare |
| Docker image | Later, per the PRD | A Linux host needs it |
| Hiding Claude's shared memory between sessions of one folder (test step 7.3) | E01 | It causes a real problem; it is Claude Code behavior, not this service's |

## Open questions

- **OQ-A — Windows agent account (AD-11):** can an NSSM service logged on as `rcsm-agent` run `claude remote-control`, and does that account's claude.ai login work for Remote Control without a desktop session? Answered by the first story of E03, a spike on Rakhitha's machine. If it fails, the fallback is to run the service itself as the owner's account and accept the deny list alone on Windows, with the risk stated.
