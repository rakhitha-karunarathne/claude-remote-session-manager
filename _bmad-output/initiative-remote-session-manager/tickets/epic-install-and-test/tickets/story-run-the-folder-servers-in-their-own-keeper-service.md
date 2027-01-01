---
id: 1
type: story
title: "Run the folder servers in their own keeper service"
parent: "epic-install-and-test"
covers: ["E03"]
invariants: ["INV-1", "INV-2", "INV-4", "INV-5"]
context:
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
after: ["epic-web-console"]
refined: true
hitl: false
risk: high
---

# Run the folder servers in their own keeper service

## Description

**Main point:** the jar runs as one of two roles (AD-11, two services chosen by Rakhitha on 2027-01-01), or as both in one process:

- `--role keeper`: the orchestrator, the config watcher, Git and the folder routes. It runs as `rcsm-agent`.
- `--role console`: login and screens. It sends `/api/folders…` requests to the keeper over a Unix domain socket (`--keeper-socket`, default `<runtime>/state/keeper.sock`).
- `--role all` (the default): both in one process, as before.

The socket carries one request per connection. The console sends one JSON line `{method, path, body (base64)}`, and the keeper answers one JSON line `{status, body}`. The folder routes are the same `FolderRoutes.route` code in both places.

**Removed:** `agent_account` and the `runuser` switch. Old settings files that still have the key load as before, and the key is ignored.

## Verification

| Case / ID | Input / Condition | Expected Observable Output | Check Method |
| --- | --- | --- | --- |
| Socket | Console with the keeper down, then up | 503, then the list, Stop, Start, 404 and 400 answers pass through | `FolderRoutesTest.consoleReachesTheKeeperOverItsSocket` |
| Old settings | `settings.json` with `agent_account` | Loads, and the key is ignored | `FolderConfigTest` |
| Two processes | Keeper and console jars with the mock claude | The console shows demo running, Restart works, stopping the console leaves servers up, and stopping the keeper stops them | Live check |

## Notes

- The keeper makes `keeper.sock` `rw-rw----` on POSIX systems, so E03 puts the console account in `rcsm-agent`'s group on Linux. On Windows, access comes from the ACL on `state/`.
