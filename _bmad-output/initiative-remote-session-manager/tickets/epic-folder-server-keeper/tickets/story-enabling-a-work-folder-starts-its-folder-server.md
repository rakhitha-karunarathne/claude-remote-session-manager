---
id: 1
type: story
title: "Enabling a work folder starts its folder server"
parent: "epic-folder-server-keeper"
covers: ["E01-REQ-01", "E01-REQ-02", "E01-REQ-03", "E01-REQ-04", "E01-REQ-05", "E01-REQ-06", "E01-REQ-07", "E01-REQ-08", "E01-REQ-12"]
okrs: ["OKR-1"]
invariants: ["INV-2", "INV-4", "INV-5", "INV-7", "INV-8", "INV-9", "INV-10"]
context:
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
  - "_bmad-output/prd-remote-session-manager/prd-remote-session-manager.md"
after: []
refined: true
hitl: false
risk: medium
---

# Enabling a work folder starts its folder server

## Description

**Main point:** the supervisor from cursor-agent-helper (`src/main/java/com/agentrunner/`) is copied into this repository under `com.rcsm`, with "worker" renamed to "folder", and it now starts `claude remote-control` instead of `agent worker`.

- **Kept as is:** the file watcher with debounce, the reconcile loop, state files with `index.json`, log rotation, the process-tree stop, `ensureGitOnPath`, and the Linux `runuser` launch (now from `agent_account`).
- **Changed:** one `--runtime-dir` replaces `--config-dir` and `--state-dir`; folder files live in `config/folders/`; the command line is AD-3's; API keys are gone and the three Claude token variables are removed from the server's environment.
- **Added:** `config/settings.json`, folder-name and runtime-folder checks, the required settings file, and `service.log` telemetry.
- **Left out:** the `admin` package (E02), service scripts and Docker (E03), restart with back-off and session records (S2, S3).

## Requirements

- **E01-REQ-01 — Folder files:** The service shall read each `config/folders/<name>.json` with `path`, `enabled`, `worktree` (default `true`), `permission_mode` and `capacity`, ignoring unknown keys.
- **E01-REQ-02 — Folder names:** IF a folder file name holds anything but lower-case letters, digits and `-`, THEN the service shall skip it and log a warning.
- **E01-REQ-03 — Global settings:** The service shall read `config/settings.json` with `session_name_prefix`, `default_permission_mode`, `default_capacity` (default 32) and `agent_account`, and use the defaults when the file is missing.
- **E01-REQ-04 — One server per folder:** WHEN a folder file is enabled, the service shall run exactly one `claude remote-control` process with the work folder as its working directory.
- **E01-REQ-05 — Command line:** The service shall start the server with `remote-control --spawn <worktree|same-dir> --capacity <n> --permission-mode <mode> --settings <runtime>/agent/session-settings.json --remote-control-session-name-prefix <prefix>-<folder>`, an empty standard input, and standard output and error appended to `state/<folder>/server.log`.
- **E01-REQ-06 — Watch:** WHEN a folder file is added, changed, disabled or removed, the service shall start, restart or stop that folder's server.
- **E01-REQ-07 — Bad folder:** IF a folder's path is missing, contains or is inside the runtime folder, or `agent/session-settings.json` is missing, THEN the service shall not start its server and shall write `failed` with the reason to `state/<folder>/server.json`.
- **E01-REQ-08 — Stop:** WHEN a server is stopped, the service shall kill its process tree.
- **E01-REQ-12 (OKR-1) — Telemetry:** The service shall append `folder.start` and `server.exit` lines with UTC timestamps to `state/<folder>/service.log`. (`server.connected` needs the log reader and lands in S3.)

## Invariants & Boundaries

- Binding invariants: `INV-2` (servers only in listed folders), `INV-4` (no API-key login), `INV-5` (no secrets in state), `INV-7` (service stop stops servers), `INV-8` (settings file passed), `INV-9` (the repository's `.claude/` stays open), `INV-10` (runtime folder outside work folders).
- Must not change: cursor-agent-helper itself; this repository's `.claude/` settings.

## Verification

| Case / ID | Input / Condition | Expected Observable Output | Check Method |
| --- | --- | --- | --- |
| E01-REQ-01, 03 | Folder file with only `path` and `enabled`; no settings file | `worktree` mode, capacity 32, default permission mode | Unit test |
| E01-REQ-02 | `config/folders/My_Repo.json` | Skipped, no server | Unit test |
| E01-REQ-04, 05 | Enabled folder, mock `claude` | One process, args equal AD-3, cwd is the folder | Smoke test with mock script (Linux) |
| E01-REQ-06 | Flip `enabled` to false, then delete the file | Server stopped, state removed | Orchestrator test with fake process controller |
| E01-REQ-07 | Folder path equals the runtime folder; settings file missing | `failed` with reason, no process | Unit test |
| INV-4 | `ANTHROPIC_API_KEY` set in the service's environment | Not in the server's environment | Unit test on the built environment |
| INV-7 | `stopAll` | Every started process is gone | Smoke test |

Verify: `mvn test` passes; with a mock `claude` on PATH, `java -jar target/remote-session-manager.jar --runtime-dir runtime --claude-command <mock>` started after adding `runtime/config/folders/demo.json` shows one mock process with the AD-3 arguments in `runtime/state/demo/server.log`.

## References

- parent — _bmad-output/initiative-remote-session-manager/tickets/epic-folder-server-keeper/epic-folder-server-keeper.md, section Requirements
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-1, AD-2, AD-3, AD-10, Consistency conventions, Structural seed and operations)
- code — https://github.com/rakhitha-karunarathne/cursor-agent-helper, src/main/java/com/agentrunner/

## Notes

- Assumption: the Java package is `com.rcsm` and the jar `remote-session-manager.jar`; the architecture names classes, not the package.
- Assumption: on Windows, a set `agent_account` refuses to start a server until E03's spike settles OQ-A, as cursor-agent-helper refuses `WORKER_OS_USER` there today.
