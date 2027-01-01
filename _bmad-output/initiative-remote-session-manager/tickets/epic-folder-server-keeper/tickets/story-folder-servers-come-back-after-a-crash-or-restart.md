---
id: 2
type: story
title: "Folder servers come back after a crash or restart"
parent: "epic-folder-server-keeper"
covers: ["E01-REQ-09", "E01-REQ-10", "E01-REQ-11"]
okrs: ["OKR-1", "OKR-2"]
invariants: ["INV-14", "INV-15", "INV-16"]
context:
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
after: [1]
refined: true
hitl: false
risk: medium
---

# Folder servers come back after a crash or restart

## Description

**Main point:** `FolderOrchestrator` starts a folder server again when it exits without a stop request, and stops trying on a folder that Claude Code does not trust.

- **Restart:** after 5 s, doubling each time to at most 5 min; the delay goes back to 5 s once a server has run for 10 min (AD-4). The watcher checks for exits every second, so a crashed server is back within about 6 s.
- **Service start:** every enabled folder starts, as story 1 already does (INV-14).
- **Not trusted:** the CLI prints `Workspace not trusted` and exits at once (hands-on step 3). The folder then shows `not_trusted` in `server.json` and stays there, across service restarts too, until its folder file changes (AD-9). The console's **Start** comes with E02.

## Requirements

- **E01-REQ-09 — Restart on exit:** IF a folder server exits without a stop request, THEN the service shall start it again after 5 s, doubling to at most 5 min, and reset the delay after 10 min of running.
- **E01-REQ-10 — Restart with the service:** WHEN the service starts, the service shall start the server of every enabled folder.
- **E01-REQ-11 — Not trusted:** IF a folder server's output since its start contains `Workspace not trusted`, THEN the service shall write `not_trusted` to `server.json` and shall not start the server again until the folder file's modified time changes.

## Invariants & Boundaries

- Binding invariants: `INV-14` (servers come back after restart), `INV-15` (crashed servers restart), `INV-16` (trust stays the owner's step: the service never writes Claude Code's trust record).
- Must not change: a stop, disable or delete still stops the server without a restart.

## Verification

| Case / ID | Input / Condition | Expected Observable Output | Check Method |
| --- | --- | --- | --- |
| E01-REQ-09 | Server dies three times quickly | Restarts due after 5 s, 10 s, 20 s; capped at 5 min; 5 s again after 10 min of running | Orchestrator test with a fake clock |
| E01-REQ-09 | Server dies, then the folder is disabled | No restart | Orchestrator test |
| E01-REQ-11 | Mock prints `Workspace not trusted` and exits | `not_trusted`, no restart; a new service keeps it; touching the file starts it | Orchestrator test and smoke test |

Verify: with the mock `claude`, killing the server process brings a new one within about 6 s; a mock that prints `Workspace not trusted` leaves `state/<folder>/server.json` at `not_trusted`.

## References

- parent — _bmad-output/initiative-remote-session-manager/tickets/epic-folder-server-keeper/epic-folder-server-keeper.md, section Requirements
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-4, AD-9)
