# Working in this repository

## Ponytail: always on

The Ponytail ruleset in `.claude/rules/ponytail.md` applies to every task, in every session and subagent. Keep it on unless the user turns it off for the session. It governs how code is written; the BMad process below governs how work moves.

## BMad: the development process

All development goes through the BMad Method skills in `.claude/skills/`. Pick the lightest route that fits:

| Work | Skill |
| :- | :- |
| Typo, config tweak or one-line edit | Edit directly, no skill |
| Story, feature, bug fix, refactor, tests, PR comments | `bmad-agent-dev` |
| One capability that needs several stories | `bmad-agent-pm` (epic PRD), then `bmad-agent-po` to slice it |
| Several coupled capabilities | `bmad-agent-pm` (PRD), with `bmad-agent-architect` and `bmad-agent-ux-designer` as needed, then `bmad-agent-po` |
| Review of a change before merging | `bmad-code-review` |
| All stories of an epic are finished | `bmad-retrospective` |

- Not sure which route fits, or what comes next? Use the `bmad` skill.
- Plans and tickets go in `_bmad-output/` and are committed.
- If a BMad step asks for more code or documents than the task needs, Ponytail wins.

## Graphify: before you explore the code

- If the `graphify` command is missing, install it: `uv tool install graphifyy==0.9.139` (the package name has two y's).
- If the repository has source code but no `graphify-out/graph.json`, run `graphify update .` first. The graph is local and not committed. `.graphifyignore` leaves out the agent tooling.
- If either step fails, say so and carry on without the graph.

## graphify

This project has a knowledge graph at graphify-out/ with god nodes, community structure, and cross-file relationships.

Rules:
- When graphify-out/graph.json exists, use the graph before your first grep, search or source-file read for a codebase question, and put this rule in every subagent prompt that explores code. For a precise structural lookup, run a terse `file:line` command — `graphify def NAME`, `graphify callers NAME` / `graphify callees NAME` (add `--depth 3` for callers of callers), `graphify chain FROM TO`, `graphify importers FILE`, `graphify tests NAME`, or `graphify outline FILE`; `callers` already cross-checks with rg, so do not grep again to confirm. Use `graphify query "<question>"` for a broad question about how a feature spans files. Read raw files only for the lines these commands point to. Use `graphify path "<A>" "<B>"` for relationships and `graphify explain "<concept>"` for focused concepts. When the answer is under a Markdown heading, `graphify section "<heading>"` prints that section's text, so the .md need not be opened. These return a scoped subgraph, usually much smaller than GRAPH_REPORT.md or raw grep output.
- If graphify-out/wiki/index.md exists, use it for broad navigation instead of raw source browsing.
- Read graphify-out/GRAPH_REPORT.md only for broad architecture review or when query/path/explain do not surface enough context.
- After modifying code, run `graphify update .` to keep the graph current (AST-only, no API cost).
- A committed graphify-out/graph.json is rewritten whole on every build, so a large diff to it in a pull request is expected. Do not flag it as churn or suggest skipping the graph rebuild or its hooks.
