---
title: "Enabling a work folder starts its folder server"
ticket: 1
status: built
interactive: false
review: "medium"
baseline_revision: "a4dcac503b92712446b1503cb34a0c3fcb4e0c17"
---

## Verification & AC Proof

`mvn -B test`: 25 tests, 0 failures, 3 skipped (Windows-only). Live run: `java -jar runtime/executable/remote-session-manager.jar --runtime-dir /tmp/rcsm-e2e/runtime --claude-command src/test/resources/mock-claude.sh`, then a folder file added while running.

| ID | Implementation (file:line) | Executed Test / Command | Observed Result |
| --- | --- | --- | --- |
| E01-REQ-01 | src/main/java/com/rcsm/FolderConfig.java:32 | FolderConfigTest.defaultsWorktreeOnAndIgnoresUnknownKeys | worktree true by default; unknown key ignored |
| E01-REQ-02 | src/main/java/com/rcsm/ConfigLoader.java:16 | FolderConfigTest.loaderSkipsBadNamesAndBadJson | `My_Repo`, `my.repo`, broken JSON skipped |
| E01-REQ-03 | src/main/java/com/rcsm/Settings.java | FolderConfigTest.settingsDefaultWhenFileMissingAndFillBlanks | defaults used; blanks filled |
| E01-REQ-04 | src/main/java/com/rcsm/FolderOrchestrator.java | FolderServerSmokeTest; live run | one mock process, cwd = work folder |
| E01-REQ-05 | src/main/java/com/rcsm/ProcessController.java:102 | ProcessControllerTest.buildsTheFixedCommandLineFromFolderAndSettings; FolderServerSmokeTest | argv equals AD-3; output in `state/demo/server.log` |
| E01-REQ-06 | src/main/java/com/rcsm/ConfigWatcher.java, FolderOrchestrator.java | FolderOrchestratorTest.startsRestartsOnChangeAndStopsOnDisableAndDelete; live run | start, restart on change, stop on disable and delete |
| E01-REQ-07 | src/main/java/com/rcsm/FolderOrchestrator.java:177 | FolderOrchestratorTest.refusesMissingPathRuntimeOverlapAndMissingSessionSettings | `failed` with reason, no process |
| E01-REQ-08 | src/main/java/com/rcsm/ProcessController.java (stop) | FolderServerSmokeTest | mock process gone after disable |
| E01-REQ-12 (OKR-1) | src/main/java/com/rcsm/StateStore.java (event) | FolderOrchestratorTest; live run | `folder.start`, `server.stop`, `server.exit` lines with UTC time |
| INV-2 | servers start only from loaded folder files | FolderOrchestratorTest | only listed folders start |
| INV-4 | src/main/java/com/rcsm/ProcessController.java:19 | ProcessControllerTest.stripsClaudeTokensFromServerEnvironment | three variables removed |
| INV-5 | FolderRuntime.java holds no secret fields | code read | no token or password in state |
| INV-7 | FolderOrchestrator.stopAll, App shutdown hook | FolderOrchestratorTest.stopAllStopsEveryServerAndExitIsLogged, noServerStartsAfterStopAll; live SIGTERM | mock stopped with the service |
| INV-8 | ProcessController `--settings` | ProcessControllerTest | settings path passed |
| INV-9 | no change to `.claude/` | git diff | unchanged |
| INV-10 | FolderOrchestrator.java:182 | FolderOrchestratorTest.refusesMissingPathRuntimeOverlapAndMissingSessionSettings | inside and parent of runtime refused |
| Windows command and `taskkill` | ProcessController | — | NOT VERIFIED (no Windows host) |

## Review

Medium, one fresh reviewer on the session model. Verdict: no blocking defects. Fixed:
- `cmd.exe /c` injection through `permission_mode`, `default_permission_mode` and `session_name_prefix` on Windows: values now limited to letters (mode) and `[a-z0-9-]` (prefix).
- `agent_account` change did not restart a running server: the full wrapped command is now compared.
- A reused PID after a reboot could be adopted and later killed: the process start time is stored and must match.
- A config event after `stopAll` could start a server: `stopping` flag.
- Log rotation of a running server's log: `shortcut:` comment added.
- Unused `.gitattributes` lines removed.

Rejected: writing `folder.start` after a successful spawn. OKR-1 is measured from the start attempt, so a failed spawn showing both lines is correct.

## Rulings

- Ruling: package `com.rcsm`, jar `remote-session-manager.jar`, one `--runtime-dir` flag - the architecture names classes only - cost if wrong: a rename.
- Ruling: default `session_name_prefix` is `rcsm` - the PRD gives no default - cost if wrong: one settings line.
- Ruling: `runuser` runs without `-p`, so HOME is the agent account's and its claude.ai login is used; the cursor-agent-helper chown of state and work folders is dropped, because AD-11 keeps `rcsm-agent` out of the runtime folder - cost if wrong: E03 grants folder rights.
- Ruling: a settings.json that fails to parse marks each folder `failed` instead of stopping the service.
