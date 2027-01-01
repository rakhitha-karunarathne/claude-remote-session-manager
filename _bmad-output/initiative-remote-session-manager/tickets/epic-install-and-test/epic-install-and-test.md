---
type: epic
title: "Install and test on Windows and Linux"
parent: "initiative-remote-session-manager"
covers: ["E03", "CAP-6"]
okrs: ["OKR-3"]
invariants: ["INV-8", "INV-9", "INV-18"]
sources:
  - "_bmad-output/prd-remote-session-manager/prd-remote-session-manager.md"
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
after: []
refined: false
risk: high
---

# Install and test on Windows and Linux

## Description

The Windows service (NSSM) and systemd unit, the `rcsm-agent` account (AD-11), the last install step that writes `agent/session-settings.json` (AD-10), the trust instructions for the owner, Cloudflare Tunnel setup (AD-12), and the mock `claude` smoke tests on both systems.

## Outcome

The same smoke tests pass on Windows and Linux, and the Windows service survives a reboot with its folder servers back (OKR-3).

## Invariants

INV-8, INV-9 and INV-18, as written in the PRD.

## Done when

- The same smoke tests pass on Windows and Linux.
- The Windows service survives a reboot with its folder servers back.

## Boundaries

- Non-goal: Docker image (Later in the PRD).

## References

- prd — _bmad-output/prd-remote-session-manager/prd-remote-session-manager.md, section Epic map (E03)
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-10, AD-11, AD-12, OQ-A)

## Notes

- Note (2027-01-01, from story 1.4): the service runs git in work folders owned by `rcsm-agent`; set Git `safe.directory` for the service account, or Git refuses them as "dubious ownership".
- Note (2027-01-01, from story 2.1): the console treats a loopback request without `Cf-Connecting-IP` as on the machine, so no other loopback proxy (ssh -R, ngrok, tailscale serve, VS Code port forwarding) may forward to port 7400; the install guide must say so.
- Open question: OQ-A, whether an NSSM service can start `claude remote-control` as `rcsm-agent` with its own claude.ai login. E03's first story is a spike on Rakhitha's machine (hitl).
