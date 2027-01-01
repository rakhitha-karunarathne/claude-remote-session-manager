---
title: "Clean up leftover worktrees from the console"
ticket: 3
status: built
baseline_revision: "bccba7049d6bf8b263c7f89081b870e9707ccd9f"
---

## Summary

- Added `GET /api/folders/{name}/worktrees` and `POST /api/folders/{name}/worktrees/{worktree}/delete` with `{anyway}` to `FolderRoutes`.
- A refusal answers 409. When unsaved work is the only reason, the reply carries `unsaved_work: true`. An unknown folder answers 404 and a bad body answers 400.
- The Folders screen has a Worktrees panel. It lists each leftover worktree with its branch and its flags (in use, unsaved work, locked). Delete turns into **Delete anyway** after an unsaved-work refusal.

## Review (medium, one fresh reviewer)

- Fixed: a bad or oversized body now answers 400 instead of 500.
- Fixed: an armed Delete anyway is cleared on sign-out.
- Fixed: the UI reads the `unsaved_work` flag instead of the error text.
- Fixed: the Delete button is disabled while its request runs.
- Kept as a `shortcut:` comment: a clean worktree can be removed just as its session reconnects. Git still refuses to remove a dirty one without anyway.

## Verification

- `mvn -B test`: 66 tests, 0 failures, 3 skipped (Windows only). This includes the real-git `FolderRoutesTest`.
- Live check: the jar and a headless browser listed a dirty worktree, refused Delete, showed Delete anyway (the button survived a refresh), then deleted the worktree.
