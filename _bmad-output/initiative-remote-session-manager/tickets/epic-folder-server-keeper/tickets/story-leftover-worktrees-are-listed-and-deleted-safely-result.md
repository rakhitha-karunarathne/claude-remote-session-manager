---
title: "Leftover worktrees are listed and deleted safely"
ticket: 4
status: built
interactive: false
review: "medium"
baseline_revision: "86cc209dad99e5e27f7d4789f72dddd9a5830783"
---

## Verification & AC Proof

`mvn -B test`: 41 tests, 0 failures, 3 skipped (Windows-only). `WorktreeServiceTest` runs against a real git 2.43 repository laid out like a worktree-mode server leaves it. No live boundary exists yet: E02's console is the first caller.

| ID | Implementation (file:line) | Executed Test / Command | Observed Result |
| --- | --- | --- | --- |
| E01-REQ-15 | src/main/java/com/rcsm/WorktreeService.java (list, unsavedWork) | listsSessionWorktreesWithInUseAndUnsavedWork; countsCommitsOnADetachedHeadAndDeletesOnlyTheSessionBranch | locked-but-offline is not in use; dirty, ahead and detached commits are unsaved; non-session worktree left out |
| E01-REQ-16 delete | WorktreeService.delete | deletesACleanLockedWorktreeAndItsBranchOnly | worktree and session branch gone; main checkout unchanged |
| E01-REQ-16 in use, unknown | WorktreeService.delete | refusesInUseAndUnknownNames | refused, nothing changed |
| INV-17 | WorktreeService.delete | keepsUnsavedWorkUnlessDeleteAnyway | refused, then removed with delete anyway |
| INV-6 | only listed names; only `worktree-<name>` branch deleted | refusesInUseAndUnknownNames; countsCommits… | `../../elsewhere` refused; a branch the session switched to is kept |
| Not a repository | WorktreeService.list | listFailsLoudlyOutsideARepository | IOException, not an empty list |
| Windows git lookup | OsSupport.gitCommand | — | NOT VERIFIED (no Windows host) |

## Review

Medium, one fresh reviewer. Fixed: the checked-out branch was deleted instead of the session branch; commits on a detached HEAD were not counted; a failing `git worktree list` read as "no leftovers"; the git timeout could not fire; the service's own git lookup ignored the Git for Windows fallback. Nothing rejected.

## Rulings

- Ruling: a worktree Git cannot read counts as unsaved, so it needs "delete anyway" - safer for INV-17 - cost if wrong: one more click.
- Note for E03: the service runs git in work folders owned by `rcsm-agent`; Git may refuse them as "dubious ownership" until `safe.directory` is set for the service account.
