---
id: 2
type: story
title: "See folders and sessions, and start or stop their servers"
parent: "epic-web-console"
covers: ["E02-REQ-07", "E02-REQ-08", "E02-REQ-10"]
okrs: ["OKR-1"]
invariants: ["INV-1", "INV-2", "INV-16"]
context:
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
  - "_bmad-output/prd-remote-session-manager/prd-remote-session-manager.md"
after: [1]
refined: true
hitl: false
risk: medium
---

# See folders and sessions, and start or stop their servers

## Description

**Main point:** the console's Folders screen lists every work folder from its file, with its server state, the New session link and its sessions, and Start, Stop and Restart act on its server.

- **API:**
  - `GET /api/folders` returns the file settings, `server.json` status and reason, and `sessions.json` for each folder.
  - `POST /api/folders/{name}/start|stop|restart` answers 404 when the name has no folder file (INV-2) and 409 when the file disables the folder.
- **Orchestrator:**
  - Stop saves a `stopped` status. That status is kept like `not_trusted`, across service restarts, until Start or a change to the folder file.
  - Start clears `stopped`, `not_trusted` and a pending restart (INV-16).
- **Read only:** the console never writes folder files (INV-1). A disabled folder must be enabled on the machine.
- **Left out:** worktrees (S3).

## Verification

| Case / ID | Input / Condition | Expected Observable Output | Check Method |
| --- | --- | --- | --- |
| E02-REQ-07 | Running folder with a Serving and a Connected line | Listed as running, with the New session link and session_1 online | `FolderRoutesTest` |
| E02-REQ-08 | Stop, service restart, then Start | Stays stopped after the restart; runs after Start; a changed file also ends the hold | `FolderOrchestratorTest` |
| INV-16 | Start on a not-trusted folder | Server starts | `FolderOrchestratorTest` |
| INV-2, E02-REQ-10 | Unknown name, `../` name, disabled folder | 404, 404, 409; nothing started | `FolderOrchestratorTest`, `FolderRoutesTest` |

Verify: with the mock claude, the console shows the demo folder running with session_mock online and its link. Stop holds across a service restart, and Start brings it back.

## References

- parent — _bmad-output/initiative-remote-session-manager/tickets/epic-web-console/epic-web-console.md, section Requirements
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-6, AD-9)
