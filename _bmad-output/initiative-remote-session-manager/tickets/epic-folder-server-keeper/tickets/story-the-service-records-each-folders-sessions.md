---
id: 3
type: story
title: "The service records each folder's sessions"
parent: "epic-folder-server-keeper"
covers: ["E01-REQ-12", "E01-REQ-13", "E01-REQ-14"]
okrs: ["OKR-1", "OKR-2"]
invariants: ["INV-5"]
context:
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
  - "_bmad-output/prd-remote-session-manager/hands-on-results.md"
after: [1]
refined: true
hitl: false
risk: medium
---

# The service records each folder's sessions

## Description

**Main point:** a new `ServerLogReader` reads each folder's `server.log` as it grows and turns the CLI's lines into session events; the service keeps them in `state/<folder>/sessions.json` (AD-5, AD-6).

- **Lines read:** `Serving … Environment ID: env_…`, `Connected · https://claude.ai/code/session_…`, `Session disconnected · session_…`, `Session completed … cse_…`, `removed worktree <path>`, and `Workspace not trusted` (moved here from the orchestrator, so only this class knows the CLI's text). Unknown lines are ignored.
- **Record:** `environment_id` and the **New session** link `https://claude.ai/code?environment=<env>`, then one entry per session with `session_id`, `worktree` (`bridge-cse_<id>`), `first_seen`, `last_connected`, `last_disconnected`, `state` and its link. Times come from the line's own `[…Z]` stamp when there is one.
- **Server exit:** every `online` session of that folder becomes `offline`.
- **Clean-up:** a `completed` session whose worktree is gone is dropped 7 days after it completed.
- **Telemetry:** the first `Connected` line after a start writes `server.connected` to `service.log` (OKR-1), which story 1 left for here.

## Requirements

- **E01-REQ-12 (OKR-1) — Telemetry:** WHEN the first `Connected` line after a start appears, the service shall append `server.connected` to `service.log`.
- **E01-REQ-13 — Session events:** WHEN the server log shows one of the lines above, the service shall update `sessions.json` as AD-6 sets out.
- **E01-REQ-14 (OKR-2) — Session record:** The service shall keep each session's entry across server and service restarts, and shall mark `online` sessions `offline` when their server exits.
- **Rotation:** IF `server.log` is shorter than the read position, THEN the reader shall start again from its beginning.

## Invariants & Boundaries

- Binding invariants: `INV-5` (no secrets in state): only IDs, times and links are stored.
- Must not change: restart and not-trusted behavior from story 2.

## Verification

| Case / ID | Input / Condition | Expected Observable Output | Check Method |
| --- | --- | --- | --- |
| E01-REQ-13 | Replay `src/test/resources/cli-logs/step6-worktree.log` (hands-on step 6) | env ID, 4 sessions; 2 completed, 2 online; worktree removal recorded | Unit test |
| E01-REQ-14 | Server exits, then a new orchestrator reads the file | online → offline; entries kept | Orchestrator test |
| E01-REQ-12 | Mock prints a `Connected` line | one `server.connected` line | Smoke test |
| Clean-up | Completed 8 days ago, worktree gone | entry dropped | Unit test |

Verify: with the mock `claude`, `state/demo/sessions.json` lists the mock's session as `online` with its claude.ai link, and `offline` after the mock is killed.

## References

- parent — _bmad-output/initiative-remote-session-manager/tickets/epic-folder-server-keeper/epic-folder-server-keeper.md, section Requirements
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-5, AD-6)
- evidence — _bmad-output/prd-remote-session-manager/hands-on-results.md, step 6

## Notes

- Decision (2027-01-01): `environment_id` goes in `sessions.json`, not `server.json`, because it belongs to the folder and survives restarts (hands-on step 6), while `server.json` is rewritten at each start.
