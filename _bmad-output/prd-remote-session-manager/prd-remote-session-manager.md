---
title: "Claude Remote Session Manager — Initiative PRD"
template: prd
version: 1.5.0
revision: "2 — one server per work folder, after the hands-on test"
status: draft
created: "2026-12-31"
updated: "2026-12-31"
sources:
  - "Requirements from Rakhitha in the project thread, 2026-12-31"
  - "https://github.com/rakhitha-karunarathne/cursor-agent-helper (README.md, docs/ARCHITECTURE.md, docs/DECISIONS.md, _bmad-output/planning-artifacts/epics.md)"
  - "https://code.claude.com/docs/en/remote-control"
  - "hands-on-results.md (Windows, Claude Code 2.1.358)"
---

# Claude Remote Session Manager — Initiative PRD

## Table of Contents

- [Problem and users](#problem-and-users): who it is for, what it replaces
- [OKRs](#okrs): how the delivery is graded
- [Scope and non-goals](#scope-and-non-goals): in, later, never, and what changes from the Cursor version
- [Invariants](#invariants): rules every epic keeps
- [Shared nouns and seams](#shared-nouns-and-seams): work folder, folder server, session, worktree
- [Journeys](#journeys): add a folder, start the folder server, open sessions, clean up worktrees
- [Capabilities Matrix](#capabilities-matrix): capabilities to epics and OKRs
- [Epic map](#epic-map): E01 to E03, and which comes first
- [Deferred decisions and risks](#deferred-decisions-and-risks): open questions and the hands-on test
- [Assumptions](#assumptions): guesses you still need to confirm

## Problem and users

**Readers:** Rakhitha, the BMad architect and the coding agents that build the epics. This PRD uses the requirements Rakhitha gave in the project thread, the [cursor-agent-helper](https://github.com/rakhitha-karunarathne/cursor-agent-helper) repository, the [Remote Control docs](https://code.claude.com/docs/en/remote-control) and the [hands-on test results](hands-on-results.md).

**Problem:** Rakhitha runs coding agents on a machine they don't sit at. With Cursor, one `agent worker` per repository is enough, because Cursor then starts any number of sessions on that worker. Claude Code is close to this: one `claude remote-control` server in a folder lets claude.ai or the Claude app start up to 32 sessions there. But the server must already run in a trusted folder, it stops when its terminal closes or the network is down for about 10 minutes, and nothing on the machine starts it, keeps it running, or cleans up after it.

**What this is:** a service on the remote machine, with a web console. Someone on the machine defines the **work folders**, one JSON file each. The service keeps one **folder server** running in each enabled work folder. Rakhitha starts new **sessions** from claude.ai or the Claude app, as Claude Code does already. The console shows each folder server's state, a link that opens a new session in that folder on claude.ai, the sessions each server serves with their links, and the Git **worktrees** left behind, so that Rakhitha can clean them up.

**Users:** the machine's owner, as the only console user. This is a personal development tool: one console login per machine, and no multi-user deployments, even when other people download it. Collaborators who share a session through claude.ai are not users of this service.

**This is a change to an existing product:** it ports cursor-agent-helper and keeps its Java code where that code works. The model is the same as Cursor's: one long-running process per repository, managed from files.

## OKRs

**Objective 1 — Work in Claude sessions on the remote machine without a terminal there.**

| ID | Measure | Today | Passable | Good | Excellent | How measured, when read | Epics |
| :- | :- | :- | :- | :- | :- | :- | :- |
| **OKR-1 — Folder ready** | Time from enabling a work folder (or starting the service) until claude.ai can start a session there | Not possible without a terminal | ≤ 60 s | ≤ 20 s | ≤ 10 s | Service log timestamps (start, then the server's "Connected" line), read in each release's real-machine test | E01 |
| **OKR-2 — Sessions come back** | Share of sessions back online when opened on claude.ai, within 10 min of the folder server restarting after a service restart, an unplanned shutdown (crash, power loss, reboot) or a network outage of up to 30 min | 0% | 90% | 100% | 100%, within 1 min | Restart and crash drill in the real-machine test, per release | E01 |
| **OKR-3 — Same on both systems** | Share of smoke tests that pass on both a Windows service and a Linux service | Cursor version: Windows and Linux | Windows 100%, Linux runs it | Both 100% | Both 100%, plus Docker | Automated tests with the mock `claude`, every pull request | E03 |

Rakhitha confirmed the Good bands of OKR-1 and OKR-2, and OKR-2's wording "back online when opened, within 10 minutes" after the hands-on test. The Passable and Excellent bands, and OKR-3, are Claude's proposals. [ASSUMPTION: Passable and Excellent bands, and OKR-3.]

**Counter-metric:** worktrees left behind fill the disk and hide work. The console shows each leftover worktree and whether it has unsaved work, which keeps OKR-2 honest: sessions coming back must not mean old worktrees piling up.

## Scope and non-goals

**In now**
- Work folders defined only on the machine, one JSON file each, which the console only shows. Each file sets the folder's path, whether it is enabled, its permission mode, and whether new sessions get their own Git worktree (on by default).
- One folder server per enabled work folder, kept running by the service, and started again after a crash, a network outage or a restart.
- A record of each session the folder servers serve, kept by the service, so that it can bring the sessions back after a crash. claude.ai and the Claude app still start the sessions.
- A console that shows, grouped by work folder: the folder server's state, a **New session** link to the folder on claude.ai, the sessions the server serves with links to them on claude.ai, and leftover worktrees.
- Start, stop and restart for each folder server, from the console.
- Delete for each leftover worktree, from the console.
- The console login, password change and two-factor codes, ported from cursor-agent-helper.
- Safe access to the console over the internet: HTTPS through a tunnel or reverse proxy, with two-factor codes required for any request that does not come from the machine itself.
- Windows first: a foreground run and a Windows service. Linux: a foreground run and a systemd service.

**Later**
- Docker image: brought in when a Linux host needs it, as cursor-agent-helper did.
- Stopping or deleting one session alone: brought in if Claude Code gains a way to do it from outside the session. Until then, Rakhitha archives a session on claude.ai.

**Never**
- More than one console user, or roles and sharing in the console.
- Adding, editing or removing work folders from the console.
- Starting sessions from the console. claude.ai and the Claude app start them.
- A terminal or shell in the console.
- Writing Claude Code's folder-trust record for the owner (see INV-16).
- Running Claude itself, storing conversations, or copying what claude.ai already shows.
- API-key or long-lived-token login (Remote Control refuses them).

**What changes from cursor-agent-helper**

| | Cursor version | This version |
| :- | :- | :- |
| Stays | Java service, one long-running process per repository, file-based config and state, log rotation, service scripts, console login and two-factor codes | Same |
| Changes | `agent worker` per repository | `claude remote-control` folder server per work folder |
| Changes | Console adds, edits and deletes agents (and clones repositories) | Console shows folders read-only, starts and stops folder servers, lists sessions, and cleans up worktrees |
| Changes | Cursor API key per worker | The claude.ai login of the account that runs the sessions, set up once on the machine |
| Added | — | Session links, leftover-worktree cleanup, "not trusted" detection, restart after network loss |
| Must not change | Stopping the service stops every process it started | Same |

## Invariants

- **INV-1 — Folders are local only:** The console shall not add, edit or remove a work folder.
- **INV-2 — Servers only in listed folders:** IF a request names a folder that has no work-folder file, THEN the service shall reject the request.
- **INV-3 — Console needs login:** IF a console request has no valid login, THEN the service shall reject the request.
- **INV-4 — No API-key login:** The service shall remove `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN` and `CLAUDE_CODE_OAUTH_TOKEN` from the environment of each folder server.
- **INV-5 — No secrets in state:** The service shall not write a password, token or Claude login to a state file or a log file.
- **INV-6 — Cleanup keeps the work folder:** IF a user deletes a leftover worktree, THEN the service shall not delete or change files in the work folder outside that worktree.
- **INV-7 — Service stop stops servers:** WHEN the service stops, the service shall stop every folder server that it started.
- **INV-8 — Runtime folder closed to sessions:** The service shall start each folder server with a settings file whose deny list blocks the Read and Edit tools under the service's runtime folder, which holds its config, state, console auth, logs and program files. The install step writes that settings file as its last step. On Windows, the rules use the `//c/...` path form, because Claude Code ignores `//C:/...` without a warning.
- **INV-9 — Development stays open:** The blocks in INV-8 and INV-18 shall apply only to folder servers that the service starts. The repository's own `.claude/settings.json` and CLAUDE.md shall not block the runtime folder, so development sessions can still read and change it.
- **INV-10 — Runtime folder outside work folders:** IF a work-folder file names a folder that contains, or is inside, the runtime folder, THEN the service shall refuse to start a folder server there.
- **INV-11 — Two-factor codes off the machine:** IF a console request comes from an address other than the machine itself and the console user has no two-factor device enrolled, THEN the service shall allow only the steps that enroll a device.
- **INV-12 — HTTPS off the machine:** IF a console request comes from an address other than the machine itself without HTTPS, THEN the service shall reject the request.
- **INV-13 — Login attempts limited:** IF a login fails 5 times in 15 minutes from one address, THEN the service shall reject logins from that address for 15 minutes.
- **INV-14 — Servers come back after restart:** WHEN the service starts, the service shall start again each folder server that was running when the service stopped, including after an unplanned shutdown.
- **INV-15 — Crashed servers restart:** IF a folder server exits without a stop request, THEN the service shall start the folder server again.
- **INV-16 — Trust stays the owner's step:** The service shall not change Claude Code's folder-trust record. IF a folder server exits with "Workspace not trusted", THEN the service shall mark the work folder "not trusted" and shall not start the folder server again until the work-folder file changes or the owner chooses Start.
- **INV-17 — Unsaved work kept:** IF a leftover worktree has uncommitted changes or commits on no other branch, THEN the service shall keep the worktree and warn, unless the owner chooses "delete anyway".
- **INV-18 — Runtime folder closed at the OS level:** The hands-on test showed that a script run through the shell gets around the deny list. So the operating system shall also block the account that runs the folder servers from reading or changing the runtime folder. How is OQ-7.

## Shared nouns and seams

| Noun | What it is | Major states | Record held by |
| :- | :- | :- | :- |
| **Work folder** | A folder on the machine, defined by one JSON file in the service's config folder; the file name without `.json` is the work folder's name | enabled, disabled, missing on disk, not trusted | Its JSON file (edited only on the machine) |
| **Folder server** | The one `claude remote-control` process that serves a work folder, in `worktree` mode or `same-dir` mode | starting, running, stopped, not trusted, failed | The operating system; process ID, environment ID and log in the folder's state |
| **Session** | One Claude Code conversation served by a folder server, started from claude.ai or the Claude app | online, offline, completed | claude.ai holds the conversation. The service keeps its own record of each session (ID, work folder, worktree, last seen), learned from the server's "Connected" and "Session completed" log lines, so that it can bring sessions back after a crash |
| **Worktree** | A Git worktree that a folder server in `worktree` mode made for one session, under `.claude/worktrees/` | in use, left behind, deleted | Git, in the work folder's repository |
| **Console user** | The person who logs in to the web console | must change password, active, two-factor enrolled | The console auth file |

```mermaid
stateDiagram-v2
  [*] --> starting: folder enabled, service start, or Start
  starting --> running: "Connected" line seen
  starting --> not_trusted: "Workspace not trusted"
  starting --> failed: exits for another reason
  running --> starting: crash, network outage, service restart (E01 brings it back)
  running --> stopped: Stop, or folder disabled
  stopped --> starting: Start
  failed --> starting: next retry
  not_trusted --> starting: owner trusts the folder, then Start
```

**Seams**

```mermaid
flowchart LR
  F[Work-folder JSON files<br/>edited on the machine] -->|read| S[Service]
  B[Browser or phone] -->|login, start, stop, clean up| C[Web console] --> S
  S -->|start, stop, keep alive| P[claude remote-control<br/>one per work folder]
  S -->|list, delete leftovers| G[Git worktrees]
  P -->|makes| G
  P <-->|sessions| A[claude.ai and Claude app<br/>owned by Anthropic]
  B -->|New session link, session links| A
  W[Windows service or systemd] -->|runs| S
```

- **Claude Code CLI** (Anthropic): the service starts it with fixed flags (`--spawn`, `--permission-mode`, `--settings`, `--remote-control-session-name-prefix`) and reads its log lines for the environment ID and session links. It needs a claude.ai subscription login and a trusted folder.
- **Git**: folder servers make worktrees; the service lists and deletes leftover ones.
- **Windows service manager (NSSM) and systemd**: keep the service running.

## Journeys

**UJ-1 — Add a work folder.** On the machine, Rakhitha trusts the folder in Claude Code once (by running `claude` there, or by trusting a parent folder). Then they add a JSON file for it to the config folder. Within a few seconds the service starts its folder server, and the console lists the folder as running. (E01, E02)

**UJ-2 — Start a session from the phone.** Rakhitha logs in to the console and chooses **New session** on a work folder (E02). claude.ai opens on that folder, and they start the session there. The folder server gives it its own worktree (E01). The console lists the session under its folder, with its link (E02).

**UJ-3 — Recover and clean up.** The machine reboots. The service starts each folder server again, and the sessions come back online (E01). Later, Rakhitha opens the console, sees the leftover worktrees with their unsaved-work state, and deletes the ones they no longer need (E01, E02).

```mermaid
flowchart TD
  A[UJ-1: trust and add folder on the machine] --> B[Folder server running]
  B --> C[UJ-2: New session link in console]
  C --> D[Session in claude.ai, own worktree]
  D --> E[Session listed in console]
  B --> F[UJ-3: reboot or outage]
  F --> B
  E --> G[Leftover worktrees: delete, warn on unsaved work]
```

## Capabilities Matrix

| ID | Capability | Owning Epics | OKRs Moved |
| :- | :- | :- | :- |
| **CAP-1 — Work-folder list** | Read the work-folder JSON files and watch them for changes | E01 | OKR-1 |
| **CAP-2 — Folder servers** | Start, stop and restart one folder server per enabled work folder, with its settings, and read its log | E01 | OKR-1, OKR-2 |
| **CAP-3 — Recovery** | Start folder servers again after a crash, a network outage or a restart; detect "not trusted" | E01 | OKR-2 |
| **CAP-4 — Worktree cleanup** | List leftover worktrees with their unsaved-work state, and delete them | E01, E02 | — |
| **CAP-5 — Web console** | Login with two-factor codes, safe internet access, folders with server state and links, sessions, cleanup | E02 | OKR-1 |
| **CAP-6 — Service install and tests** | Windows service, Linux service, runtime-folder block, mock `claude` smoke tests | E03 (E01 ships the foreground run) | OKR-3 |

## Epic map

### E01: Folder server keeper
- Owns CAP-1, CAP-2, CAP-3 and the service side of CAP-4.
- Delivers the Java service, ported from cursor-agent-helper, that reads the work-folder JSON files and keeps one folder server running per enabled folder, with state files and logs. Runs in the foreground on Windows first, then Linux.
- Done when: enabling a work folder starts its server; claude.ai starts two sessions there, each in its own worktree; killing the server or restarting the service brings both sessions back; leftover worktrees are listed with their unsaved-work state.
- Moves OKR-1 and OKR-2. Needs nothing from other epics.
- Saved for this epic: "this is ofcourse when running. if we do this during dev we will not be able to dev".
- Saved for this epic: "we can block the entire runtime and config structure from agents".
- Saved for this epic: "the config folders should be [blocked] to any sessions to read or modify using claude.md files".
- Saved for this epic (decided, was OQ-6): each work folder sets its permission mode in its JSON file, with a service-wide default. Rakhitha also asked for a choice per session ("if posible do it"); with one server per folder, the server's mode applies to every session it starts, and step 6 showed claude.ai lets the owner change one session's permission mode.
- Saved for this epic (decided, was OQ-4): a worktree with uncommitted changes or an unpushed branch is kept with a warning, with a "delete anyway" option (INV-17).
- Saved for this epic: "sessions restart automatically in case of a unplanned shutdown".
- Saved for this epic: "I like being able to start sessions from claude itself. but if the app need to track each session for later thats ok."
- Saved for this epic: "there must be a global session name prefix (from configuration file) followed by the name of work folder (name of json file in config)". Decided format: `<prefix>-<work folder>-<name>`, for example `home-pc-myrepo-fix-login`. The service passes `<prefix>-<work folder>` with `--remote-control-session-name-prefix`. Step 6 showed claude.ai ignores the prefix in session names (OQ-11). Sessions can be renamed on claude.ai.
- Saved for this epic: "git worktree must be a option … selected by default". Now a per-folder setting: `worktree` mode by default, `same-dir` when off. Worktree branches are the CLI's own (`worktree-bridge-<id>`), not `rcsm/<session-name>` as first decided.
- Saved for this epic: "windows come first. but it should work on both windows and linux".

### E02: Web console
- Owns CAP-5 and the console side of CAP-4.
- Delivers the console for the machine's owner: the ported login and two-factor codes, safe access over the internet (INV-11 to INV-13), work folders grouped with their server state, **New session** link, session links and **Start**, **Stop** and **Restart**, and leftover worktrees with **Delete**.
- Done when: UJ-2 and UJ-3 work from a phone browser on a mobile network, over HTTPS, with no terminal on the machine.
- Moves OKR-1. Needs E01's folder, session and worktree calls.
- Saved for this epic: "in the ui sessions should be grouped per work folder there should be a link to navigate to that session on claude.ai".
- Saved for this epic: "I want auth on this too so I can access this over web."
- Saved for this epic: "UI should not allow adding more folders to the list of work folders. that should be a local action only."

### E03: Install and test on Windows and Linux
- Owns CAP-6.
- Delivers the Windows service (NSSM) and the systemd unit, the last install step that writes the runtime-folder settings file and the OS-level block (INV-8, INV-18), the trust instructions for the owner, and the mock `claude` for automated tests.
- Done when: the same smoke tests pass on Windows and Linux, and the Windows service survives a reboot with its folder servers back.
- Moves OKR-3. Needs E01, and E02 for the console smoke tests.
- Saved for this epic: "it should be possible to run as a windows service too."
- Saved for this epic: blocking the runtime folder from sessions, "we could may be do it as a last deployment step".

**First epic:** E01, because E02 and E03 both build on it, and it holds the unknowns about Claude Code's behavior.

## Deferred decisions and risks

| ID | Decision or question | Settled by | Needed by |
| :- | :- | :- | :- |
| **OQ-1 — Server model** | Decided by Rakhitha after the hands-on test: one folder server per work folder; claude.ai starts sessions | Done | — |
| **OQ-2 — Session link and ID** | Answered by the test: the server log prints the environment ID and a "Connected · <session URL>" line for each session | Done | — |
| **OQ-3 — Delete on claude.ai** | The service cannot archive a session; Rakhitha archives on claude.ai. A stopped server's sessions show offline | Done | — |
| **OQ-5 — Folder trust** | Decided: the owner trusts folders on the machine (one folder, or one parent folder that holds only their own repositories); the service detects "not trusted" (INV-16) | Done | — |
| **OQ-7 — OS-level block** | How the OS keeps sessions out of the runtime folder: run the folder servers under a second Windows account (with its own claude.ai login) that NTFS denies on the runtime folder, as cursor-agent-helper's worker account does on Linux; or Claude Code's own sandbox, if it works on Windows | Architect | Before E03 |
| **OQ-8 — Internet route** | Which route the install supports first: Cloudflare Tunnel (no open port, HTTPS included), or HTTPS served by the service behind an open port | Architect, with Rakhitha | Before E02 |
| **OQ-9 — Bringing sessions back** | Step 6 showed that a server killed hard does not bring back its sessions when it starts again, and that `--session-id` brings back one session per process (once, it connected a different session from the one asked for). Step 7 checks a clean stop, ways to stop without a terminal, and `--session-id` run inside each session's worktree. The architecture then decides how the service brings sessions back (INV-14, INV-15) | Hands-on test step 7, then architect | Before E01 |
| **OQ-11 — Session names** | Step 6 showed claude.ai names sessions "Session 1", "Session 2" and ignores `--remote-control-session-name-prefix`; it lets the owner rename a session and set one session's permission mode. Step 7.4 checks where the prefix shows, if anywhere. If nowhere, the name rule (`<prefix>-<work folder>-<name>`) applies only to what the console shows | Hands-on test step 7, then Rakhitha | Before E02 |
| **OQ-10 — Listing sessions** | Is the server log enough to list a folder's sessions, including which are still online, or is there a better source? | Architect, then E01 | During E01 |

**Risks**
- **Login on a Windows service:** Remote Control needs a claude.ai subscription login, which belongs to a Windows user. A service under LocalSystem has none. E03 runs the folder servers under an account that has the login (OQ-7).
- **Login expiry:** if the claude.ai login expires, every folder server stops at the same time. E01 logs the error, and the console shows it.
- **CLI changes:** the service depends on `claude remote-control` flags and log lines that Anthropic can change. E01 keeps all CLI calls and log parsing in one class and tests it against the mock.
- **Long outages:** after about 4 hours down, a restarted server cannot bring old sessions back. Their conversations stay on claude.ai, offline.
- **Console on the internet:** anyone who gets in can stop servers and delete worktrees. Sessions themselves are reached only through claude.ai. INV-11 to INV-13 apply, and E02 gets a security review before release.
- **Parent-folder trust:** trusting one parent folder also trusts every repository cloned there later, with its hooks and settings. E03's instructions say so.

**Gate:** hands-on test step 7 (OQ-9, OQ-11) on Rakhitha's Windows machine, before E01 starts. Owner: Rakhitha.

## Assumptions

- Passable and Excellent bands of OKR-1 and OKR-2, and all of OKR-3, are Claude's proposals.
