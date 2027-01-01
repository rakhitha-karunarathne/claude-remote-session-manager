---
title: "The service records each folder's sessions"
ticket: 3
status: built
interactive: false
review: "medium"
baseline_revision: "ba1606aa17a1cdf9bbb8e222549aa8e093d89f20"
---

## Verification & AC Proof

`mvn -B test`: 35 tests, 0 failures, 3 skipped (Windows-only); the smoke test passed 3 more runs in a row. Live run of the packaged jar with the mock: `sessions.json` showed `env_mock`, the New session link and `session_mock` online with its link; after `kill -9` it showed offline; `service.log` had `server.connected`.

| ID | Implementation (file:line) | Executed Test / Command | Observed Result |
| --- | --- | --- | --- |
| E01-REQ-12 (OKR-1) | src/main/java/com/rcsm/FolderOrchestrator.java (readLog) | FolderOrchestratorTest.sessionsGoOffline…; FolderServerSmokeTest; live run | one `server.connected` per start |
| E01-REQ-13 | src/main/java/com/rcsm/ServerLogReader.java, SessionRecord.java | ServerLogReaderTest.replaysTheHandsOnStepSixLogIntoSessions | env ID, 4 sessions, 2 completed, worktree removal recorded |
| E01-REQ-14 (OKR-2) | SessionRecord.serverExited, FolderOrchestrator.markOffline | FolderOrchestratorTest.sessionsGoOfflineWhenTheServerExitsAndSurviveAServiceRestart | offline on crash and on stop; kept over a service restart |
| Rotation | ServerLogReader.read | ServerLogReaderTest.readsOnlyNewCompleteLinesAndRestartsAfterRotation | shorter log read from the start; split line and split UTF-8 character read whole |
| Clean-up | SessionRecord.prune | ServerLogReaderTest.prunesCompletedSessionsAfterSevenDaysOnceTheWorktreeIsGone | dropped after 7 days only when the worktree is gone |
| INV-5 | SessionRecord fields | code read | IDs, times and links only |

## Review

Medium, one fresh reviewer. Fixed: a stopped server left its sessions `online` forever (now offline on stop, disable, delete and service stop); UTF-8 split across reads lost a line (the reader now advances only past complete lines). Accepted with a `shortcut:` comment: lines an adopted server wrote while the service was down are skipped. Noted: clean-up runs at each server start.

## Rulings

- Ruling: `environment_id` and the New session link live in `sessions.json`, not `server.json` - the ID belongs to the folder across restarts - cost if wrong: E02 reads another file.
