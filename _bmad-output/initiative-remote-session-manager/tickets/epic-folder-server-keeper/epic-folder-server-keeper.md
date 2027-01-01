---
type: epic
title: "Folder server keeper"
parent: "initiative-remote-session-manager"
covers: ["E01", "CAP-1", "CAP-2", "CAP-3", "CAP-4"]
okrs: ["OKR-1", "OKR-2"]
invariants: ["INV-2", "INV-4", "INV-5", "INV-6", "INV-7", "INV-8", "INV-9", "INV-10", "INV-14", "INV-15", "INV-16", "INV-17"]
sources:
  - "_bmad-output/prd-remote-session-manager/prd-remote-session-manager.md"
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
companions:
  - "_bmad-output/prd-remote-session-manager/hands-on-results.md"
after: []
refined: true
risk: high
---

# Folder server keeper

## Description

The Java service, ported from [cursor-agent-helper](https://github.com/rakhitha-karunarathne/cursor-agent-helper) (AD-1), reads `config/folders/*.json` and keeps one `claude remote-control` folder server running per enabled work folder (AD-2, AD-3), restarts it after a crash or a service restart (AD-4), stops retrying on an untrusted folder (AD-9), records the sessions it serves from its log (AD-5, AD-6), and lists and deletes leftover worktrees (AD-7). It runs in the foreground; the services are E03's.

## Outcome

Rakhitha enables a work folder on the machine and can start sessions there from claude.ai within 20 s (OKR-1), and the sessions come back online when opened after a crash or restart (OKR-2).

## OKRs

| ID | Measure | Baseline | Passable | Good | Excellent | How Measured | Owning Stories |
| --- | --- | --- | --- | --- | --- | --- | --- |
| OKR-1 | Time from enabling a folder or starting the service until claude.ai can start a session | Not possible | ≤ 60 s | ≤ 20 s | ≤ 10 s | `folder.start` to `server.connected` in `service.log` | S1, S2 |
| OKR-2 | Sessions back online when opened, within 10 min of a restart | 0% | 90% | 100% | 100%, within 1 min | Restart drill, `last_connected` in `sessions.json` | S2, S3 |

## Invariants

INV-2, INV-4 to INV-10 and INV-14 to INV-17, as written in the [PRD](../../../prd-remote-session-manager/prd-remote-session-manager.md#invariants).

## Requirements

- **E01-REQ-01 — Folder files:** The service shall read each `config/folders/<name>.json` with keys `path`, `enabled`, `worktree` (default `true`), `permission_mode`, `capacity`, ignoring unknown keys.
- **E01-REQ-02 — Folder names:** IF a folder file name holds anything but lower-case letters, digits and `-`, THEN the service shall skip it and log why.
- **E01-REQ-03 — Global settings:** The service shall read `config/settings.json` with `session_name_prefix`, `default_permission_mode`, `default_capacity` (32) and `agent_account`.
- **E01-REQ-04 — One server per folder:** WHEN a folder file is enabled, the service shall run exactly one `claude remote-control` process with the work folder as its working directory.
- **E01-REQ-05 — Command line:** The service shall start the folder server with `--spawn <worktree|same-dir> --capacity <n> --permission-mode <mode> --settings <runtime>/agent/session-settings.json --remote-control-session-name-prefix <prefix>-<folder>`, an empty standard input, and its output in `state/<folder>/server.log`.
- **E01-REQ-06 — Watch:** WHEN a folder file is added, changed, disabled or removed, the service shall start, restart or stop its server within the config watcher's debounce.
- **E01-REQ-07 — Bad folder:** IF a folder's path does not exist, contains or is inside the runtime folder, or the settings file is missing, THEN the service shall not start its server and shall mark the folder `failed` with the reason.
- **E01-REQ-08 — Stop:** WHEN a server is stopped, the service shall kill its process tree.
- **E01-REQ-09 — Restart on exit:** IF a folder server exits without a stop request, THEN the service shall start it again after 5 s, doubling to at most 5 min, and reset the delay after 10 min of running.
- **E01-REQ-10 — Restart with the service:** WHEN the service starts, the service shall start the server of every enabled folder.
- **E01-REQ-11 — Not trusted:** IF a folder server writes `Workspace not trusted`, THEN the service shall set the folder to `not_trusted` and shall not start it again until its file changes or the owner chooses Start.
- **E01-REQ-12 (OKR-1) — Telemetry:** The service shall write `folder.start`, `server.connected` and `server.exit` with UTC timestamps to `state/<folder>/service.log`.
- **E01-REQ-13 — Session events:** WHEN the server log shows `Serving … Environment ID`, `Connected ·`, `Session disconnected ·`, `Session completed` or `removed worktree`, the service shall update `state/<folder>/server.json` and `sessions.json` as AD-6 sets out.
- **E01-REQ-14 (OKR-2) — Session record:** The service shall keep each session's `session_id`, `worktree`, `first_seen`, `last_connected`, `last_disconnected` and `state` across server and service restarts.
- **E01-REQ-15 — Worktree list:** The service shall list worktrees under `<folder>/.claude/worktrees/bridge-cse_*` with in-use and unsaved-work flags as AD-7 sets out.
- **E01-REQ-16 — Worktree delete:** WHEN the owner deletes a leftover worktree, the service shall unlock, remove and delete its branch, refusing while in use and, with unsaved work, unless "delete anyway" is chosen.

## Story Coverage Matrix

| Story | Chunky Vertical Slice | Requirements Covered | Binding Invariants | OKRs Moved |
| --- | --- | --- | --- | --- |
| **S1** | Port the supervisor: enabling a folder file starts its folder server | E01-REQ-01 to 08, E01-REQ-12 | INV-2, INV-4, INV-5, INV-7, INV-8, INV-9, INV-10 | OKR-1 |
| **S2** | Folder servers come back after a crash or restart; untrusted folders stop | E01-REQ-09 to 11 | INV-14, INV-15, INV-16 | OKR-1, OKR-2 |
| **S3** | The service records the sessions each server serves | E01-REQ-13, 14 | INV-5 | OKR-2 |
| **S4** | Leftover worktrees listed and deleted safely | E01-REQ-15, 16 | INV-6, INV-17 | — |

## Done when

- Enabling a work folder starts its server; claude.ai starts two sessions there, each in its own worktree.
- Killing the server or restarting the service brings both sessions back when opened (OKR-2).
- Leftover worktrees are listed with their unsaved-work state.
- Automated tests with a mock `claude` cover every requirement above.

## Boundaries

- Non-goal: the console and its HTTP API (E02); services, the `rcsm-agent` account on Windows, writing the settings file (E03).
- Touch point: `agent/session-settings.json` — E01 passes and requires it; E03 writes it.

## References

- parent — _bmad-output/initiative-remote-session-manager/initiative-remote-session-manager.md
- prd — _bmad-output/prd-remote-session-manager/prd-remote-session-manager.md, section Epic map (E01)
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-1 to AD-9, Consistency conventions)

## Notes

- Decision (2027-01-01): no epic PRD; the PRD's saved notes, the architecture spine and the hands-on results settle how E01 works.
- Decision (2027-01-01): Sofia's split into four stories; S1 is the port, because every later story builds on its classes.
