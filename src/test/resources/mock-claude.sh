#!/usr/bin/env bash
# Stand-in for `claude remote-control` in smoke tests: records cwd and argv beside the
# work folder, prints a Serving line like the real CLI, then waits to be killed.
set -euo pipefail
{
  printf 'cwd=%s\n' "$PWD"
  printf 'arg=%s\n' "$@"
} > "$(dirname "$PWD")/mock-claude-record.txt"
echo "Serving $PWD · Spawn mode: worktree · Environment ID: env_mock"
while true; do sleep 3600; done
