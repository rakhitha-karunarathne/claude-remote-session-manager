---
title: "Run the folder servers in their own keeper service"
ticket: 1
status: built
baseline_revision: "dc029c0b148c0bf44a716d2863144937a7c80d3d"
---

## Summary

- `--role keeper`, `--role console` and `--role all` (the default). The console forwards `/api/folders…` to the keeper over a Unix domain socket. Both sides share `FolderRoutes.route`.
- `agent_account` and the `runuser` switch are removed. An old settings key is ignored.

## Review (medium, one fresh reviewer)

- Fixed: the console cuts off a keeper that does not answer within 60 s, with a 504.
- Fixed: on POSIX the socket is `rw-rw----`, set at every keeper start.
- Fixed: an out-of-range status from the keeper becomes 502, and bad base64 gets 400.
- Fixed: `--interactive` and `--no-console` are rejected with `--role console`.
- Accepted: over the socket, a body over 4 KB on Start, Stop or Restart answers 400. In one process it is ignored. The console never sends one.

## Verification

- `mvn -B test`: 65 tests, 0 failures, 2 skipped (Windows only). This includes `KeeperSocketTest` and the socket path in `FolderRoutesTest`.
- Live check: the keeper and the console ran as two processes with the mock claude. The browser showed demo running, and Restart worked. Stopping the console left the servers running, and stopping the keeper stopped them.
- Not verified: Windows AF_UNIX and the NSSM accounts. That is story 3.2, on Rakhitha's machine.
