---
title: "Log in to the console, safely from outside"
ticket: 1
status: built
baseline_revision: "5e174993bb644bd441689618635927b8fa898728"
---

## Summary

Ported cursor-agent-helper's `admin` package to `com.rcsm.admin` and its web files to `src/main/resources/web/`, without the fleet routes and views. The service serves the console on `127.0.0.1:7400` (`--console-bind`, `--console-port`, `--no-console`), with auth kept in `<runtime>/admin/`.

- `Access` decides what comes from outside the machine (AD-12), and `AdminHttpServer` refuses it without HTTPS (INV-12).
- From outside, with no device enrolled, only login, the session check and enrollment work (INV-11).
- `LoginLimiter` blocks an address after 5 failed password or code checks in 15 minutes (INV-13). IPv6 addresses count by /64, and bad codes also count for the account across addresses.

## Review (medium, one fresh reviewer)

- Fixed: IPv6 clients counted by /64, and stale limiter entries pruned.
- Fixed: bad codes counted for the account as well.
- Fixed: current-password and code checks on password change, add device and remove device are now limited.
- Fixed: removed the first-time enrollment panel, which nothing showed.
- Noted for E03: no other loopback proxy may forward to the console.

## Verification

- `mvn -B test`: 62 tests, 0 failures, 3 skipped (Windows only). This includes the new `RemoteAccessTest`.
- The jar served the console on 127.0.0.1. A headless browser logged in, changed the password, and switched between Folders and Account with no script errors.
- Not verified: a real Cloudflare Tunnel (E03).
