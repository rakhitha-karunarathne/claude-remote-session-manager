---
id: 1
type: story
title: "Log in to the console, safely from outside"
parent: "epic-web-console"
covers: ["E02-REQ-01", "E02-REQ-02", "E02-REQ-03", "E02-REQ-04", "E02-REQ-05", "E02-REQ-06"]
invariants: ["INV-3", "INV-5", "INV-11", "INV-12", "INV-13"]
context:
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
  - "_bmad-output/prd-remote-session-manager/prd-remote-session-manager.md"
after: ["epic-folder-server-keeper"]
refined: true
hitl: false
risk: high
---

# Log in to the console, safely from outside

## Description

**Main point:** cursor-agent-helper's `admin` package and web files are copied into `com.rcsm.admin` and `src/main/resources/web/`, the fleet routes and views are removed, and the service serves the console on `127.0.0.1:7400` from `<runtime>/admin`.

- **Kept as is:** login, forced first password change, TOTP enrollment and check, the device list, the JWT and the password hashing.
- **Changed:** `AdminApi` takes a `Routes` hook for later stories' folder routes; the UI has a Folders placeholder and the Account view.
- **Added:** `Access` (from outside = non-loopback peer, or `Cf-Connecting-IP` from a loopback peer), the HTTPS check from outside, the enrolled-device check from outside, `LoginLimiter`, and `--console-bind`, `--console-port`, `--no-console`.
- **Left out:** folder and worktree routes and views (S2, S3); the tunnel setup (E03).

## Verification

| Case / ID | Input / Condition | Expected Observable Output | Check Method |
| --- | --- | --- | --- |
| E02-REQ-01, 02 | Ported auth tests | Pass; no token answers 401 | Unit tests |
| E02-REQ-03, 04 | `Cf-Connecting-IP` without `X-Forwarded-Proto: https` | 403 HTTPS required | `RemoteAccessTest` |
| E02-REQ-05 | From outside, no device enrolled | Login works; password change and `/api/folders` answer 403 | `RemoteAccessTest` |
| E02-REQ-06 | Five bad logins from one address | Sixth answers 429 with `Retry-After: 900`; another address still logs in | `RemoteAccessTest` |

Verify: `mvn test` passes; the jar serves the console on `127.0.0.1:7400`, and login, password change and the Account view work in a browser.

## References

- parent — _bmad-output/initiative-remote-session-manager/tickets/epic-web-console/epic-web-console.md, section Requirements
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-12)
- code — https://github.com/rakhitha-karunarathne/cursor-agent-helper, src/main/java/com/agentrunner/admin/

## Notes

- The default admin/admin password can be changed only on the machine, so first login happens there (INV-11 allows only enrollment steps from outside).
