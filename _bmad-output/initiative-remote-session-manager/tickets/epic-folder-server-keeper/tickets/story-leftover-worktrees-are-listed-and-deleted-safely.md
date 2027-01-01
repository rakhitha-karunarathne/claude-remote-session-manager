---
id: 4
type: story
title: "Leftover worktrees are listed and deleted safely"
parent: "epic-folder-server-keeper"
covers: ["E01-REQ-15", "E01-REQ-16"]
invariants: ["INV-6", "INV-17"]
context:
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
after: [3]
refined: true
hitl: false
risk: medium
---

# Leftover worktrees are listed and deleted safely

## Description

**Main point:** a new `WorktreeService` lists a work folder's session worktrees and deletes one on the owner's request, using Git's own commands (AD-7). E02's console will call it; this story gives it no screen.

- **List:** `git worktree list --porcelain` entries under `<folder>/.claude/worktrees/bridge-cse_*`, each with its branch, its session, `in_use` (its session is `online` in `sessions.json`, not Git's `locked` flag, which stays after a crash) and `unsaved_work` (`git status --porcelain` is not empty, or its branch has commits that no other branch or remote branch holds).
- **Delete:** refused while in use, and refused with unsaved work unless "delete anyway". Otherwise `git worktree unlock`, `git worktree remove` (with `--force` only for "delete anyway"), then `git branch -D worktree-bridge-cse_<id>`.
- **Safe input:** only a name that the list returned is accepted, so a request cannot reach any other path (INV-6).

## Requirements

- **E01-REQ-15 — Worktree list:** The service shall list worktrees under `<folder>/.claude/worktrees/bridge-cse_*` with `in_use` and `unsaved_work` as AD-7 sets out.
- **E01-REQ-16 — Worktree delete:** WHEN the owner deletes a worktree, the service shall unlock it, remove it and delete its branch.
- **E01-REQ-16 — In use:** IF the worktree is in use, THEN the service shall refuse the delete.
- **E01-REQ-16 — Unsaved work:** IF the worktree has unsaved work and "delete anyway" is not chosen, THEN the service shall refuse the delete and keep the worktree (INV-17).
- **Unknown name:** IF the name is not in the folder's list, THEN the service shall refuse the delete and touch nothing.

## Invariants & Boundaries

- Binding invariants: `INV-6` (cleanup keeps the work folder), `INV-17` (unsaved work kept).
- Must not change: the CLI's own worktree removal when a session completes.

## Verification

| Case / ID | Input / Condition | Expected Observable Output | Check Method |
| --- | --- | --- | --- |
| E01-REQ-15 | Repo with a clean locked worktree, one with an uncommitted file, one with a new commit, one whose session is online | flags match | Test with a real git repository |
| E01-REQ-16 | Delete the clean one | worktree and branch gone; main checkout unchanged | Same |
| INV-17 | Delete the dirty one, then with "delete anyway" | refused, then removed | Same |
| In use / unknown | Delete the online one; delete `../x` | refused, nothing changed | Same |

Verify: in a test repository, a clean leftover worktree is deleted with its branch; one with uncommitted changes is kept unless "delete anyway" is chosen.

## References

- parent — _bmad-output/initiative-remote-session-manager/tickets/epic-folder-server-keeper/epic-folder-server-keeper.md, section Requirements
- architecture — _bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md (AD-7)
