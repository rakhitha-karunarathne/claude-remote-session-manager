---
type: initiative
title: "Work in Claude sessions on the remote machine without a terminal there"
okrs: ["OKR-1", "OKR-2", "OKR-3"]
sources:
  - "_bmad-output/prd-remote-session-manager/prd-remote-session-manager.md"
companions:
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
  - "_bmad-output/prd-remote-session-manager/hands-on-results.md"
risk: high
---

# Work in Claude sessions on the remote machine without a terminal there

## Description

A service on the remote machine keeps one `claude remote-control` folder server running in each enabled work folder, brings it back after a crash, outage or reboot, and shows folders, sessions and leftover worktrees in a web console. It ports [cursor-agent-helper](https://github.com/rakhitha-karunarathne/cursor-agent-helper). The full problem, journeys and invariant text are in the [PRD](../prd-remote-session-manager/prd-remote-session-manager.md); the decisions are in the [architecture spine](../arch-spine-remote-session-manager/arch-spine-remote-session-manager.md).

## Outcome

Rakhitha starts and resumes Claude sessions on the remote machine from claude.ai or a phone, with each folder ready within 20 s (OKR-1) and sessions back online when opened within 10 min of a restart (OKR-2).

## OKRs

Copied from the PRD, section OKRs.

| ID | Measure | Baseline | Passable | Good | Excellent | How Measured | Owning Children |
| --- | --- | --- | --- | --- | --- | --- | --- |
| OKR-1 | Time from enabling a work folder (or starting the service) until claude.ai can start a session there | Not possible without a terminal | ≤ 60 s | ≤ 20 s | ≤ 10 s | `folder.start` to `server.connected` in `service.log`, each release's real-machine test | E01 |
| OKR-2 | Share of sessions back online when opened on claude.ai, within 10 min of the folder server restarting | 0% | 90% | 100% | 100%, within 1 min | Restart and crash drill, per release | E01 |
| OKR-3 | Share of smoke tests that pass on both Windows and Linux | Cursor version: both | Windows 100%, Linux runs | Both 100% | Both 100%, plus Docker | Automated tests with the mock `claude`, every pull request | E03 |

## Capabilities

| ID | Capability / Workstream | Owning Children | OKRs Moved |
| --- | --- | --- | --- |
| CAP-1 | Work-folder list | E01 | OKR-1 |
| CAP-2 | Folder servers | E01 | OKR-1, OKR-2 |
| CAP-3 | Recovery | E01 | OKR-2 |
| CAP-4 | Worktree cleanup | E01, E02 | — |
| CAP-5 | Web console | E02 | OKR-1 |
| CAP-6 | Service install and tests | E03 (E01 ships the foreground run) | OKR-3 |

## Invariants

INV-1 to INV-18 apply as written in the [PRD, section Invariants](../prd-remote-session-manager/prd-remote-session-manager.md#invariants). Each epic lists the ones that bind it.

## Done when

- UJ-1, UJ-2 and UJ-3 from the PRD work on Rakhitha's Windows machine, from a phone, over HTTPS.
- OKR-1 and OKR-2 reach Good in the restart drill; OKR-3 reaches Good in the automated tests.

## Boundaries

- Non-goal: everything under "Never" and "Later" in the PRD's Scope.
- Touch point: Claude Code CLI `claude remote-control` — started and read by E01 only.

## References

- prd — _bmad-output/prd-remote-session-manager/prd-remote-session-manager.md, section Epic map
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md

## Notes

- Decision (2027-01-01): epics E01 to E03 taken verbatim from the PRD's Epic map, in its order.
- Open question: OQ-A (Windows agent account) is answered by E03's first story, a spike.
