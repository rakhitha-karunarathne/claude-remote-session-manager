---
type: epic
title: "Web console"
parent: "initiative-remote-session-manager"
covers: ["E02", "CAP-4", "CAP-5"]
okrs: ["OKR-1"]
invariants: ["INV-1", "INV-2", "INV-3", "INV-5", "INV-11", "INV-12", "INV-13", "INV-16", "INV-17"]
sources:
  - "_bmad-output/prd-remote-session-manager/prd-remote-session-manager.md"
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
after: []
refined: true
risk: high
---

# Web console

## Description

The console for the machine's owner, served by the service on `127.0.0.1:7400` (AD-12): cursor-agent-helper's `admin` package for login, password change and two-factor codes, the internet-access rules (INV-11 to INV-13), work folders grouped with their server state, the **New session** link, session links, **Start**, **Stop** and **Restart**, and leftover worktrees with **Delete**. It reads E01's state files and calls `FolderOrchestrator` and `WorktreeService`.

## Outcome

Rakhitha runs UJ-2 and UJ-3 from a phone browser on a mobile network, over HTTPS through Cloudflare Tunnel, with no terminal on the machine.

## Invariants

INV-1, INV-2, INV-3, INV-5, INV-11, INV-12, INV-13, INV-16 and INV-17, as written in the PRD.

## Requirements

- **E02-REQ-01 — Ported login:** The console shall keep cursor-agent-helper's login, forced first password change, two-factor enrollment, code check and device list, with the same `/api/auth/*` routes.
- **E02-REQ-02 — Login needed:** IF an `/api/` request other than login or code check has no valid token, THEN the console shall answer 401 (INV-3).
- **E02-REQ-03 — From outside:** The console shall treat a request as from outside the machine when its peer address is not loopback or it carries `Cf-Connecting-IP` (AD-12).
- **E02-REQ-04 — HTTPS outside:** IF a request from outside the machine does not come through a loopback proxy that reports `X-Forwarded-Proto: https`, THEN the console shall answer 403 (INV-12).
- **E02-REQ-05 — Two-factor outside:** IF a request from outside the machine comes while no two-factor device is enrolled, THEN the console shall allow only login, the session check and device enrollment, and answer 403 to the rest (INV-11).
- **E02-REQ-06 — Login attempts:** IF password or code checks fail 5 times in 15 minutes from one address, THEN the console shall refuse logins from that address for 15 minutes (INV-13).
- **E02-REQ-07 — Folders:** The console shall list every work folder with its file settings, server state and reason, the **New session** link, and its sessions with their state and claude.ai links, grouped by folder.
- **E02-REQ-08 — Start, Stop, Restart:** WHEN the owner chooses Start, Stop or Restart on a listed folder, the service shall do it; a Stop shall hold across service restarts until Start or the folder file changes; Start shall also clear `not_trusted` (INV-16).
- **E02-REQ-09 — Worktrees:** The console shall list each folder's leftover worktrees with `in_use` and `unsaved_work`, and delete one on request, refusing as `WorktreeService` does unless "delete anyway" is chosen (INV-17).
- **E02-REQ-10 — Read-only folders:** The console shall not add, edit or remove a work folder (INV-1), and shall act only on folders that have a folder file (INV-2).

## Story Coverage Matrix

| Story | Chunky Vertical Slice | Requirements Covered | Binding Invariants | OKRs Moved |
| --- | --- | --- | --- | --- |
| **S1** | Log in to the console, safely from outside | E02-REQ-01 to 06 | INV-3, INV-5, INV-11, INV-12, INV-13 | — |
| **S2** | See folders and sessions; Start, Stop, Restart | E02-REQ-07, 08, 10 | INV-1, INV-2, INV-16 | OKR-1 |
| **S3** | Clean up leftover worktrees | E02-REQ-09 | INV-6, INV-17 | — |

## Done when

- UJ-2 and UJ-3 work from a phone browser on a mobile network, over HTTPS.
- A security review of the console passes before release.

## Boundaries

- Non-goal: adding, editing or removing work folders; starting sessions; a terminal; more than one user.
- Touch point: `FolderOrchestrator`, `WorktreeService`, `state/<folder>/*.json` — owner: epic-folder-server-keeper.
- Touch point: Cloudflare Tunnel setup — owner: epic-install-and-test.

## References

- prd — _bmad-output/prd-remote-session-manager/prd-remote-session-manager.md, section Epic map (E02)
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-6, AD-7, AD-12)
- code — https://github.com/rakhitha-karunarathne/cursor-agent-helper, src/main/java/com/agentrunner/admin/ and src/main/resources/web/

## Notes

- Decision (2027-01-01): no separate `arch-epic`; the HTTP API follows cursor-agent-helper's `AdminApi` (routes under `/api/`, JSON `{ "error": "<text>" }` with the HTTP status) and is listed in each story. Rakhitha asked to build all stories in one pass.
- Decision (2027-01-01): a default password cannot be changed from outside the machine, because INV-11 allows only enrollment steps there. So the first login, password change and first device enrollment happen on the machine, and nobody who reaches the tunnel first can claim the console with `admin`/`admin`.
