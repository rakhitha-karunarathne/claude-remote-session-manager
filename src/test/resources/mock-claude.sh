#!/usr/bin/env bash
# Stand-in for `claude remote-control` in smoke tests: records cwd and argv beside the
# work folder, prints a Serving line like the real CLI, then waits to be killed.
set -euo pipefail
if [[ -e "$(dirname "$PWD")/mock-claude-untrusted" ]]; then
  echo "Error: Workspace not trusted. Please run \`claude\` in $PWD first to review and accept the workspace trust dialog." >&2
  exit 1
fi
{
  printf 'cwd=%s\n' "$PWD"
  printf 'arg=%s\n' "$@"
} > "$(dirname "$PWD")/mock-claude-record.txt"
echo "Serving $PWD · Spawn mode: worktree · Environment ID: env_mock"
echo "Connected · https://claude.ai/code/session_mock?from=cli"
while true; do sleep 3600; done
