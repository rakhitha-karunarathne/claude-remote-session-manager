---
title: "See folders and sessions, and start or stop their servers"
ticket: 2
status: built
baseline_revision: "b264e643265018b9f80c3b7734c06a6157c26b91"
---

## Summary

- Added `FolderRoutes`: `GET /api/folders`, plus `POST /api/folders/{name}/start|stop|restart`. They answer 404 for a name with no folder file and 409 for a disabled folder.
- Added `FolderOrchestrator.start`, `stop` and `restart`, and a `stopped` status. It is held, like `not_trusted`, across service restarts until Start or a change to the folder file.
- Start clears `not_trusted` (INV-16).
- The Folders screen shows each folder with its settings, a server badge and reason, the New session link, its session links, and Start/Stop/Restart. It refreshes every 5 s.

## Review (medium, one fresh reviewer)

- Fixed: the Folders poll now signs out when the session expires.
- Fixed: a failed action's error stays visible instead of being cleared by the refresh.
- Fixed: Stop on a disabled folder answers 409.
- Known, older limit: a folder file that becomes invalid drops out of the list and can't be stopped from the console.

## Verification

- `mvn -B test`: 65 tests, 0 failures, 3 skipped (Windows only).
- Live check: the jar, run with the mock claude and a headless browser, showed demo running with session_mock online. Stop held across a service restart, and Start brought it back.
