---
title: "Folder servers come back after a crash or restart"
ticket: 2
status: built
interactive: false
review: "medium"
baseline_revision: "cb12995a7a05914cbb4adc9f109a73030ea47e7b"
---

## Verification & AC Proof

`mvn -B test`: 30 tests, 0 failures, 3 skipped (Windows-only). Live run of the packaged jar with the mock: `kill -9` of the server gave `server.exit`, `server.restart_scheduled delay=5s`, then `folder.start` 5 s later; SIGTERM to the service stopped the mock.

| ID | Implementation (file:line) | Executed Test / Command | Observed Result |
| --- | --- | --- | --- |
| E01-REQ-09 | src/main/java/com/rcsm/FolderOrchestrator.java (reapDead, tick) | FolderOrchestratorTest.restartsAnExitedServerWithDoublingDelayCappedAndReset, noRestartOnceTheFolderIsDisabled; FolderServerSmokeTest.killedServerComesBackAndUntrustedFolderStops; live run | 5, 10, 20 … 300 s, 5 s after 10 min; no restart after disable |
| E01-REQ-10 | FolderOrchestrator.bootstrap | FolderOrchestratorTest (bootstrap starts enabled folders) | every enabled folder starts |
| E01-REQ-11 | FolderOrchestrator.reapDead, applyDesired, stopAll | FolderOrchestratorTest.notTrustedStaysStoppedAcrossServiceRestartUntilTheFileChanges; smoke test | `not_trusted`, kept over a clean service stop and restart; a changed file starts it |
| INV-14 | bootstrap | as above | servers start with the service |
| INV-15 | reapDead, tick | as above | crashed servers restart |
| INV-16 | no write to Claude Code's trust record | code read | the service only reads the log |
| OKR-1 | restart 5 s + 1 s tick | live run | back in about 5 s |
| Real CLI `Workspace not trusted` text | — | — | NOT VERIFIED here; recorded in hands-on step 3 |

## Review

Medium, one fresh reviewer. Fixed: `not_trusted` was removed by a clean `stopAll` (high); a log rotated at start hid the trust error once; state of a folder whose file vanished stayed behind; CRLF line endings normalized to LF. Nothing rejected.

## Rulings

- Ruling: exits and due restarts are checked once a second, separate from the 10 s log maintenance - a crash is then back in about 6 s (OKR-1 Good is 20 s) - cost if wrong: one more timer value.
- Ruling: the console's **Start** for a `not_trusted` folder is left to E02; until then, touching the folder file starts it.
