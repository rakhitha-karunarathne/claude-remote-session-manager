# Hands-on test: Claude Remote Control on Windows

This test answers the questions the architecture depends on: OQ-1, OQ-2, OQ-3 and OQ-7 in the [PRD](prd-remote-session-manager.md#deferred-decisions-and-risks). It takes about 20 minutes. Run it in PowerShell on the Windows machine that will host the service, signed in as the account the service will run under.

Write down what you see for each step, or paste the output in the project thread.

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
      "Read(//C:/rcsm-test/runtime/**)",
      "Edit(//C:/rcsm-test/runtime/**)"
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

- **Record:** for each one, did Claude see "secret"? If the first request is not blocked, try `Read(//c/rcsm-test/runtime/**)` instead and note which form works.

## 5. Two sessions at once

Start step 1's command twice in two PowerShell windows, with names `rcsm-a` and `rcsm-b`.

- **Record:** do both show on claude.ai and work at the same time?

## Clean up

Archive the test sessions on claude.ai, then delete `C:\rcsm-test`.
