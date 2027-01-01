---
type: epic
title: "Web console"
parent: "initiative-remote-session-manager"
covers: ["E02", "CAP-4", "CAP-5"]
okrs: ["OKR-1"]
invariants: ["INV-1", "INV-3", "INV-5", "INV-11", "INV-12", "INV-13"]
sources:
  - "_bmad-output/prd-remote-session-manager/prd-remote-session-manager.md"
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
after: []
refined: false
risk: high
---

# Web console

## Description

The console for the machine's owner: the login and two-factor codes ported from cursor-agent-helper's `admin` package, safe access over the internet through Cloudflare Tunnel (AD-12), work folders with their server state, a **New session** link, session links, **Start**, **Stop** and **Restart**, and leftover worktrees with **Delete**.

## Outcome

Rakhitha runs UJ-2 and UJ-3 from a phone browser on a mobile network, over HTTPS, with no terminal on the machine.

## Invariants

INV-1, INV-3, INV-5, INV-11, INV-12 and INV-13, as written in the PRD.

## Done when

- UJ-2 and UJ-3 work from a phone browser on a mobile network, over HTTPS.
- A security review of the console passes before release.

## Boundaries

- Non-goal: adding, editing or removing work folders; starting sessions; a terminal.
- Touch point: E01's folder, session and worktree calls.

## References

- prd — _bmad-output/prd-remote-session-manager/prd-remote-session-manager.md, section Epic map (E02)
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-6, AD-7, AD-12)

## Notes

- Open question: the console HTTP API and screens are deferred to E02's `arch-epic` (architecture spine, Contract index).
