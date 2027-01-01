---
id: 3
type: story
title: "Clean up leftover worktrees from the console"
parent: "epic-web-console"
covers: ["E02-REQ-09"]
invariants: ["INV-6", "INV-17"]
context:
  - "_bmad-output/arch-spine-remote-session-manager/arch-spine-remote-session-manager.md"
  - "_bmad-output/prd-remote-session-manager/prd-remote-session-manager.md"
after: [2]
refined: true
hitl: false
risk: medium
---

# Clean up leftover worktrees from the console

## Description

**Main point:** each folder on the Folders screen has a Worktrees button. It lists the folder's leftover session worktrees with their `in_use` and `unsaved_work` flags, and Delete removes one through `WorktreeService`.

- **API:**
  - `GET /api/folders/{name}/worktrees` lists the folder's leftover worktrees.
  - `POST /api/folders/{name}/worktrees/{worktree}/delete` takes `{anyway}` and answers 409 when `WorktreeService` refuses.
  - Both answer 404 for a name with no folder file.
- **UI:**
  - A refusal for unsaved work shows the reason and turns the button into **Delete anyway**.
  - A worktree in use has no Delete button.
  - The list is fetched when it is opened and after each delete, not on every 5 s refresh, because each listing runs git in every worktree.

## Verification

| Case / ID | Input / Condition | Expected Observable Output | Check Method |
| --- | --- | --- | --- |
| E02-REQ-09 | Clean and dirty leftover worktrees | Both listed; dirty refused with 409 until `anyway`; clean deleted; the work folder's files untouched | `FolderRoutesTest` (real git) |
| INV-2 | Unknown folder | 404 | `FolderRoutesTest` |

Verify: a clean leftover worktree is deleted from the console; one with uncommitted changes is refused until delete anyway is chosen.

## References

- parent — _bmad-output/initiative-remote-session-manager/tickets/epic-web-console/epic-web-console.md, section Requirements
