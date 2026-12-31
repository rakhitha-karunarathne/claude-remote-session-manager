---
title: "Claude Remote Session Manager — Initiative PRD"
template: prd
version: 1.5.0
status: draft
created: "2026-12-31"
updated: "2026-12-31"
sources:
  - "Requirements from Rakhitha in the project thread, 2026-12-31"
  - "https://github.com/rakhitha-karunarathne/cursor-agent-helper (README.md, docs/ARCHITECTURE.md, docs/DECISIONS.md, _bmad-output/planning-artifacts/epics.md)"
  - "https://code.claude.com/docs/en/remote-control"
---

# Claude Remote Session Manager — Initiative PRD

## Table of Contents

- [Problem and users](#problem-and-users): who it is for, what it replaces
- [OKRs](#okrs): how the delivery is graded
- [Scope and non-goals](#scope-and-non-goals): in, later, never, and what changes from the Cursor version
- [Invariants](#invariants): rules every epic keeps
- [Shared nouns and seams](#shared-nouns-and-seams): work folder, session, worktree, Claude Code
- [Journeys](#journeys): add a folder, start a session, stop, start again, delete
- [Capabilities Matrix](#capabilities-matrix): capabilities to epics and OKRs
- [Epic map](#epic-map): E01 to E03, and which comes first
- [Deferred decisions and risks](#deferred-decisions-and-risks): open questions and the hands-on test
- [Assumptions](#assumptions): guesses you still need to confirm

## Problem and users

**Readers:** Rakhitha, the BMad architect and the coding agents that build the epics. This PRD uses the requirements Rakhitha gave in the project thread, the [cursor-agent-helper](https://github.com/rakhitha-karunarathne/cursor-agent-helper) repository, and the [Remote Control docs](https://code.claude.com/docs/en/remote-control).

**Problem:** Rakhitha runs coding agents on a machine they don't sit at. With Cursor, one `agent worker` per repository is enough, because Cursor then starts any number of sessions on that worker. Claude Code works differently. A `claude remote-control` process must already run in a folder before claude.ai or the Claude app can reach it, and nothing on the remote machine starts, lists or stops those processes.

**What this is:** a service on the remote machine, with a web console. Someone on the machine lists the **work folders** in a local file. From the console, Rakhitha starts a **session** in any work folder (in its own Git **worktree** by default), sees every session the service runs with its claude.ai link, and stops, starts again or deletes each one. Then they work in the session from claude.ai or the Claude app as usual.

**Users:** the machine's owner, as the only console user. This is a personal development tool: one console login per machine, and no multi-user deployments, even when other people download it. Collaborators who share a session through claude.ai are not users of this service.

**This is a change to an existing product:** it ports cursor-agent-helper and keeps its Java code where that code works.

## OKRs

**Objective 1 — Start and control Claude sessions on the remote machine without a terminal there.**

| ID | Measure | Today | Passable | Good | Excellent | How measured, when read | Epics |
| :- | :- | :- | :- | :- | :- | :- | :- |
| **OKR-1 — Start to ready** | Time from **Start** in the console until claude.ai lists the session | Not possible without a terminal | ≤ 60 s | ≤ 20 s | ≤ 10 s | Service log timestamps (request, then session URL seen), read in each release's real-machine test | E01, E02 |
| **OKR-2 — Sessions come back** | Share of running sessions back online by themselves after a service restart, an unplanned shutdown (crash, power loss, reboot) or a network outage of up to 30 min | 0% | 90% | 100% | 100%, with no message lost | Planned restart and outage drill in the real-machine test, per release | E01 |
| **OKR-3 — Same on both systems** | Share of smoke tests that pass on both a Windows service and a Linux service | Cursor version: Windows and Linux | Windows 100%, Linux runs it | Both 100% | Both 100%, plus Docker | Automated tests with the mock `claude`, every pull request | E03 |

Rakhitha confirmed the Good bands of OKR-1 and OKR-2. The Passable and Excellent bands, and OKR-3, are Claude's proposals. [ASSUMPTION: Passable and Excellent bands, and OKR-3.]

**Counter-metric:** sessions left running that nobody uses keep the machine busy. The console shows when each session was started, which keeps OKR-2 honest: sessions coming back must not mean old sessions piling up.

## Scope and non-goals

**In now**
- A local work-folder list, which the service reads and the console only shows.
- Start a session in a work folder. **Use a Git worktree** is a checkbox, selected by default. **Permission mode** is a choice on the same form, set at first to the folder's default. The form also takes a session name.
- A session list, grouped by work folder, with name, worktree, state, start time and a link that opens the session on claude.ai.
- Stop, start again and delete for each session.
- The console login, password change and two-factor codes, ported from cursor-agent-helper.
- Safe access to the console over the internet: HTTPS through a tunnel or reverse proxy, with two-factor codes required for any request that does not come from the machine itself.
- Windows first: a foreground run and a Windows service. Linux: a foreground run and a systemd service.

**Later**
- Docker image: brought in when a Linux host needs it, as cursor-agent-helper did.
- Other per-session settings, such as the model: brought in when a default is not enough.

**Never**
- More than one console user, or roles and sharing in the console.
- Adding, editing or removing work folders from the console.
- Running Claude itself, storing conversations, or copying what claude.ai already shows.
- API-key or long-lived-token login (Remote Control refuses them).

**What changes from cursor-agent-helper**

| | Cursor version | This version |
| :- | :- | :- |
| Stays | Java service, file-based config and state, log rotation, service scripts, console login and two-factor codes | Same |
| Changes | One `agent worker` per repository, started from a JSON file | Sessions started from the console, in folders from a local list |
| Changes | Console adds, edits and deletes agents (and clones repositories) | Console shows folders read-only, and manages sessions only |
| Changes | Cursor API key per worker | The service account's claude.ai login, set up once on the machine |
| Added | — | Git worktree per session, restart after network loss, session links |
| Must not change | Stopping the service stops every process it started | Same |

## Invariants

- **INV-1 — Folders are local only:** The console shall not add, edit or remove a work folder.
- **INV-2 — Sessions only in listed folders:** IF a start request names a folder that is not in the work-folder list, THEN the service shall reject the request.
- **INV-3 — Console needs login:** IF a console request has no valid login, THEN the service shall reject the request.
- **INV-4 — No API-key login:** The service shall remove `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN` and `CLAUDE_CODE_OAUTH_TOKEN` from the environment of each session process.
- **INV-5 — No secrets in state:** The service shall not write a password, token or Claude login to a state file or a log file.
- **INV-6 — Delete keeps the work folder:** IF a user deletes a session, THEN the service shall not delete or change files in the work folder.
- **INV-7 — Service stop stops sessions:** WHEN the service stops, the service shall stop every session process that it started.
- **INV-8 — Runtime folder closed to sessions:** The service shall start each session process with a deny list that blocks reading and changing anything under the service's runtime folder, which holds its config, state, console auth, logs and program files. The install step writes the deny list into a settings file in the runtime folder as its last step, and the service passes that file with `--settings`, because Claude Code enforces a deny list and only reads a CLAUDE.md file as guidance. A CLAUDE.md rule can add to the deny list (OQ-7).
- **INV-9 — Development stays open:** The block in INV-8 shall apply only to session processes that the service starts. The repository's own `.claude/settings.json` and CLAUDE.md shall not block the runtime folder, so development sessions can still read and change it.
- **INV-10 — Runtime folder outside work folders:** IF a work-folder file names a folder that contains, or is inside, the runtime folder, THEN the service shall refuse to start sessions in that folder.
- **INV-11 — Two-factor codes off the machine:** IF a console request comes from an address other than the machine itself and the console user has no two-factor device enrolled, THEN the service shall allow only the steps that enroll a device.
- **INV-12 — HTTPS off the machine:** IF a console request comes from an address other than the machine itself without HTTPS, THEN the service shall reject the request.
- **INV-13 — Login attempts limited:** IF a login fails 5 times in 15 minutes from one address, THEN the service shall reject logins from that address for 15 minutes.
- **INV-14 — Sessions come back after restart:** WHEN the service starts, the service shall start again each session that was running when the service stopped, including after an unplanned shutdown.
- **INV-15 — Crashed sessions restart:** IF a session process exits without a Stop request, THEN the service shall start the session again.

## Shared nouns and seams

| Noun | What it is | Major states | Record held by |
| :- | :- | :- | :- |
| **Work folder** | A folder on the machine, defined by one JSON file in the service's config folder; the file name without `.json` is the work folder's name | listed, missing on disk, not trusted by Claude Code | Its JSON file (edited only on the machine) |
| **Session** | One Claude Code conversation that the service started in a work folder. Its name is `<global prefix>-<work folder name>-<name entered at start>` | starting, running, stopped, failed, deleted | The service's state files; the conversation itself on claude.ai |
| **Session process** | The `claude remote-control` process that serves one session | alive, exited | The operating system; process ID in the session's state file |
| **Worktree** | A Git worktree that the service made for one session | created, in use, removed | Git, in the work folder's repository |
| **Console user** | The person who logs in to the web console | must change password, active, two-factor enrolled | The console auth file |

```mermaid
stateDiagram-v2
  [*] --> starting: Start (E02 to E01)
  starting --> running: session link seen
  starting --> failed: process exits
  running --> stopped: Stop
  running --> starting: network loss or service restart (E01 brings it back)
  stopped --> starting: Start again (same session)
  failed --> starting: Start again
  stopped --> deleted: Delete
  failed --> deleted: Delete
  deleted --> [*]
```

**Seams**

```mermaid
flowchart LR
  F[Work-folder file<br/>edited on the machine] -->|read| S[Session service]
  B[Browser or phone] -->|login, start, stop, delete| C[Web console] --> S
  S -->|start, stop, resume| P[claude remote-control<br/>one per session]
  S -->|add, remove| G[Git worktrees]
  P <-->|conversation| A[claude.ai and Claude app<br/>owned by Anthropic]
  B -->|open session link| A
  W[Windows service or systemd] -->|runs| S
```

- **Claude Code CLI** (Anthropic): the service starts it with fixed flags and reads the session link from its output. It needs a claude.ai subscription login and a trusted folder.
- **Git**: the service makes and removes worktrees.
- **Windows service manager (NSSM) and systemd**: keep the service running.

## Journeys

**UJ-1 — Add a work folder.** On the machine, Rakhitha adds a JSON file for the folder to the config folder and trusts the folder in Claude Code once. Within a few seconds the console lists it. (E01)

**UJ-2 — Start a session from the phone.** Rakhitha logs in to the console (E02) and chooses **Start** on a work folder, with **Use a Git worktree** selected (E02). The service makes a worktree and starts a session process there (E01). The console shows the session as running, with its link (E02). Rakhitha opens the link and works in claude.ai or the Claude app.

**UJ-3 — Stop, start again, delete.** Rakhitha stops a session; its process ends and the console shows it as stopped (E01, E02). Later they start it again, and the same conversation comes back. When it is no longer needed, they delete it; the service removes the session's worktree and its record (E01).

```mermaid
flowchart TD
  A[UJ-1: add folder on the machine] --> B[Console lists folder]
  B --> C[UJ-2: Start, worktree selected]
  C --> D[Running session with link]
  D --> E[Work in claude.ai or app]
  D --> F[UJ-3: Stop]
  F --> G[Start again: same conversation]
  G --> D
  F --> H[Delete: worktree and record removed]
```

## Capabilities Matrix

| ID | Capability | Owning Epics | OKRs Moved |
| :- | :- | :- | :- |
| **CAP-1 — Work-folder list** | Read the work-folder JSON files and watch them for changes | E01 | OKR-1 |
| **CAP-2 — Session lifecycle** | Start, stop, start again and delete sessions, with or without a worktree | E01 | OKR-1, OKR-2 |
| **CAP-3 — Session recovery** | Bring sessions back after a service restart or network loss | E01 | OKR-2 |
| **CAP-4 — Web console** | Login with two-factor codes, safe internet access, read-only folder list, session list and actions | E02 | OKR-1 |
| **CAP-5 — Service install and tests** | Windows service, Linux service, mock `claude` smoke tests | E03 (E01 ships the foreground run) | OKR-3 |

## Epic map

### E01: Session service
- Owns CAP-1, CAP-2 and CAP-3.
- Delivers the Java service, ported from cursor-agent-helper, that reads the work-folder JSON files and runs one session process per session, with state files and logs. Runs in the foreground on Windows first, then Linux.
- Done when: from a small command-line or HTTP call, a session starts in a worktree, shows on claude.ai, stops, starts again with the same conversation, and is deleted with its worktree.
- Moves OKR-1 and OKR-2. Needs nothing from other epics.
- Saved for this epic: "this is ofcourse when running. if we do this during dev we will not be able to dev".
- Saved for this epic: "we can block the entire runtime and config structure from agents".
- Saved for this epic: "the config folders should be [blocked] to any sessions to read or modify using claude.md files".
- Saved for this epic (decided, was OQ-6): each work folder sets a default permission mode in the local file, with a service-wide default when a folder sets none; Rakhitha: "per folder. also can this be a setting when opening a session? if posible do it". This needs one process per session (OQ-1).
- Saved for this epic (decided, was OQ-4): when a deleted session's worktree has uncommitted changes or an unpushed branch, delete keeps the worktree and warns, with a "delete anyway" option.
- Saved for this epic: "sessions restart automatically in case of a unplanned shutdown".
- Saved for this epic: "session creation should allow entering a name for sessions. and also there must be a global session name prefix (from configuration file) followed by the name of work folder (name of json file in config)". [ASSUMPTION: the full name is `<prefix>-<work folder>-<entered name>`, and the service adds a short random name when none is entered.]
- Saved for this epic (decided): each worktree gets a new branch `rcsm/<session-name>`, made from the work folder's current branch.
- Saved for this epic: "git worktree must be a option when starting the session … selected by default"; "windows come first. but it should work on both windows and linux".

### E02: Web console
- Owns CAP-4.
- Delivers the console for the machine's owner: the ported login and two-factor codes, safe access over the internet (INV-11 to INV-13), a read-only folder list with **Start**, and the session list with links, **Stop**, **Start** and **Delete**.
- Done when: UJ-2 and UJ-3 work from a phone browser on a mobile network, over HTTPS, with no terminal on the machine.
- Moves OKR-1. Needs E01's start, stop and list calls.
- Saved for this epic: "in the ui sessions should be grouped per work folder there should be a link to navigate to that session on claude.ai".
- Saved for this epic: a session-name field on the Start form.
- Saved for this epic: a permission-mode choice on the Start form, set at first to the folder's default.
- Saved for this epic: "I want auth on this too so I can access this over web."
- Saved for this epic: "UI should not allow adding more folders to the list of work folders. that should be a local action only."

### E03: Install and test on Windows and Linux
- Owns CAP-5.
- Delivers the Windows service (NSSM, running as the account that holds the Claude login), the systemd unit, the last install step that writes the runtime-folder deny list (INV-8), and the mock `claude` for automated tests.
- Done when: the same smoke tests pass on Windows and Linux, and the Windows service survives a reboot with its sessions back.
- Moves OKR-3. Needs E01, and E02 for the console smoke tests.
- Saved for this epic: "it should be possible to run as a windows service too."
- Saved for this epic: blocking the runtime folder from sessions, "we could may be do it as a last deployment step".

**First epic:** E01, because E02 and E03 both build on its calls, and it holds the unknowns about Claude Code's behavior. [ASSUMPTION: Rakhitha is least sure of E01, since it depends on how `claude remote-control` behaves.]

## Deferred decisions and risks

| ID | Decision or question | Settled by | Needed by |
| :- | :- | :- | :- |
| **OQ-1 — One process per session?** | Run one `claude remote-control --spawn session` per session (full control of each session), or one server per folder (claude.ai can also start sessions, but the service cannot stop one session alone) | Architect, from the hands-on test | Before E01 starts |
| **OQ-2 — Session link and ID** | Can the service read each session's ID and link from the CLI's output or files, so it can show the link and resume by `--session-id`? | Hands-on test (Rakhitha runs it) | Before E01 starts |
| **OQ-3 — Delete on claude.ai** | Does delete also archive the session on claude.ai, or only remove it from the service? | Hands-on test, then E01 | During E01 |
| **OQ-5 — Folder trust** | Should the service check that a folder is trusted and show "not trusted" in the console, given that a background service cannot answer the trust prompt? | E01 | During E01 |
| **OQ-7 — Blocking the runtime folder** | Which deny rules cover file tools and shell commands on Windows and Linux; whether sandboxing is also needed, since a deny list stops `cat` or `type` on a path but not every script; and whether a CLAUDE.md rule adds anything without writing into the work folder | Architect, checked in the hands-on test | Before E01 starts |
| **OQ-8 — Internet route** | Which route the install supports first: Cloudflare Tunnel (no open port, HTTPS included), or HTTPS served by the service behind an open port | Architect, with Rakhitha | Before E02 starts |

**Risks**
- **Login on a Windows service:** Remote Control needs a claude.ai subscription login, which belongs to a Windows user. A service under LocalSystem has none. E03 runs the service under the owner's account, and the hands-on test checks it.
- **Login expiry:** if the claude.ai login expires, every session stops at the same time. E01 logs the error, and the console shows it.
- **CLI changes:** the service depends on `claude remote-control` flags and output that Anthropic can change. E01 keeps all CLI calls in one class and tests it against the mock.
- **Console on the internet:** anyone who gets in can run code on the machine through a session. INV-11 to INV-13 apply, and E02 gets a security review before release.
- **Network loss:** the server process exits after about 10 minutes without network. E01 starts it again (CAP-3).

**Gate:** the hands-on test on Rakhitha's Windows machine (OQ-1, OQ-2 and OQ-3), before E01 starts. Owner: Rakhitha.

## Assumptions

- Passable and Excellent bands of OKR-1 and OKR-2, and all of OKR-3, are Claude's proposals.
- A session's full name is `<prefix>-<work folder>-<entered name>`, with a random name when none is entered (E01).
- E01 is the epic Rakhitha is least sure of (Epic map).
