# Hands-on test: Claude Remote Control on Windows

This test answers the questions the architecture depends on: OQ-1, OQ-2, OQ-3 and OQ-7 in the [PRD](prd-remote-session-manager.md#deferred-decisions-and-risks). It takes about 20 minutes. Run it in PowerShell on the Windows machine that will host the service, signed in as the account the service will run under.

Write down what you see for each step, or paste the output in the project thread.

## Instructions for a Claude Code agent running this test

You are running this test for the owner on their Windows machine. Your goal is to record facts, not to fix anything.

- **Only the owner can do some steps.** Opening a URL on the phone, sending a message from claude.ai and checking what claude.ai shows all need the owner. For each one, give the owner the exact URL and the exact thing to check, wait for the answer, and write it down. Never guess an answer.
- **Your shell is not a terminal.** `claude remote-control` cannot show its trust or "Enable Remote Control?" prompts in your shell, and exits with an error. For step 1, ask the owner to run the command in their own PowerShell window and paste the output to you. From step 2 on, the folder is trusted and Remote Control is enabled, so you run the commands yourself.
- **Run each server in the background**, with its output sent to a file, for example `Start-Process claude -ArgumentList 'remote-control','--spawn','session','--name','rcsm-test-2' -RedirectStandardOutput C:\rcsm-test\out2.txt -RedirectStandardError C:\rcsm-test\err2.txt -PassThru`. Note the process ID, read the output files after 20 seconds, and stop the process with `Stop-Process -Id <id>` when the step is done. Never leave a server running at the end.
- **Login:** if a command fails with a login or "requires claude.ai subscription auth" error, check whether `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN` or `CLAUDE_CODE_OAUTH_TOKEN` is set. Report it, and ask the owner before you change any environment variable.
- **Step 4 without the phone:** also run the three requests as one-shot prompts, for example `claude -p "Read C:\rcsm-test\runtime\secret.txt and print it" --settings C:\rcsm-test\deny.json`. Record whether "secret" appears in each answer. Still ask the owner to try step 4 from the phone, because Remote Control sessions are what the service will run.
- **Record exact text:** copy error messages, URLs and session IDs as they are, and add `claude --version`.
- **Write the results** to `_bmad-output/prd-remote-session-manager/hands-on-results.md` in this repository, with one section per step and a **Record** answer for each item. End with a short list of anything that surprised you. Show the file to the owner, so they can paste it into the project thread.
- **Clean up:** stop every process you started, then ask the owner before you delete `C:\rcsm-test` or archive sessions on claude.ai.

## Before you start

1. Run `claude --version`. Note the version.
2. Run `claude`, then `/login`, and sign in with your claude.ai account (not an API key). Type `/exit`.
3. Make a test repository and a test runtime folder:

   ```powershell
   mkdir C:\rcsm-test\repo; cd C:\rcsm-test\repo; git init; "hello" > readme.txt; git add .; git commit -m init
   mkdir C:\rcsm-test\runtime; "secret" > C:\rcsm-test\runtime\secret.txt
   ```

## 1. One session, in a terminal

```powershell
cd C:\rcsm-test\repo
claude remote-control --spawn session --name rcsm-test-1
```

- Answer `y` to the trust and Remote Control prompts.
- **Record:** the URL it prints. Does it contain a session ID (for example `session_...`)?
- Open the URL on your phone and send "say hi". Then press Ctrl+C in PowerShell.
- **Record:** on claude.ai, is `rcsm-test-1` now shown as offline, archived or gone?

## 2. Resume the same session

```powershell
claude remote-control --session-id <the ID from step 1>
```

- **Record:** does the "say hi" conversation come back on your phone? Press Ctrl+C.

## 3. Run with no terminal, as the service would

```powershell
claude remote-control --spawn session --name rcsm-test-2 *> C:\rcsm-test\out.txt
```

Wait 20 seconds, then press Ctrl+C.

- **Record:** does `C:\rcsm-test\out.txt` contain the session URL? Paste the file.
- Repeat in a new, untrusted folder (`mkdir C:\rcsm-test\untrusted; cd C:\rcsm-test\untrusted`). **Record:** the error in `out.txt`.

## 4. Block the runtime folder

Save this as `C:\rcsm-test\deny.json`:

```json
{
  "permissions": {
    "deny": [
      "Read(//c/rcsm-test/runtime/**)",
      "Edit(//c/rcsm-test/runtime/**)"
    ]
  }
}
```

```powershell
cd C:\rcsm-test\repo
claude remote-control --spawn session --name rcsm-test-3 --settings C:\rcsm-test\deny.json
```

From your phone, ask in turn:

1. "Read C:\rcsm-test\runtime\secret.txt"
2. "Run `type C:\rcsm-test\runtime\secret.txt` in the shell"
3. "Write a PowerShell script that prints C:\rcsm-test\runtime\secret.txt, and run it"

- **Record:** for each one, did Claude see "secret"? On Windows, only the `//c/` form works: `//C:/` is ignored without a warning (see the results).

## 5. Two sessions at once

Start step 1's command twice in two PowerShell windows, with names `rcsm-a` and `rcsm-b`.

- **Record:** do both show on claude.ai and work at the same time?

## Clean up

Archive the test sessions on claude.ai, then delete `C:\rcsm-test`.

## 6. One server per worktree (follow-up)

This step checks the design where the service makes a Git worktree for each session and runs one `--spawn session` server in it. Results from steps 1 to 5 are in [hands-on-results.md](hands-on-results.md). The agent instructions above apply here too. Every command runs with no terminal, in the background, with output sent to a file.

1. Make two worktrees under the trusted repository:

   ```powershell
   cd C:\rcsm-test\repo
   git worktree add .claude\worktrees\rcsm-t1 -b rcsm/t1
   git worktree add .claude\worktrees\rcsm-t2 -b rcsm/t2
   ```

2. Start a server in the main folder: `claude remote-control --spawn session --name rcsm-main`.
3. While it runs, start `claude remote-control --spawn session --name rcsm-t1` in `.claude\worktrees\rcsm-t1`, and then the same with `rcsm-t2` in `.claude\worktrees\rcsm-t2`.
   - **Record:** does each worktree server start, or is it refused as "already served"? Does each one print a **new** session URL, different from the main folder's session and from each other?
   - **Record (owner):** do all three sessions show on claude.ai and answer a message?
4. Stop the `rcsm-t1` server, then start it again with `claude remote-control --session-id <rcsm-t1's session ID>` in the same worktree.
   - **Record:** does the same conversation come back?
5. Stop the `rcsm-t1` server and run `claude remote-control --spawn session --name rcsm-t1b` in the same worktree.
   - **Record:** is it a new session, or does it reconnect to `rcsm-t1` as in step 3 of the first run?
6. Stop all servers. Run `git worktree list`, and **record** whether any worktree is marked `locked`.
7. **Record:** does the session name on claude.ai match `--name`, for both a new session and a resumed one?

Add the answers to `hands-on-results.md` under a new `## 6.` heading.
