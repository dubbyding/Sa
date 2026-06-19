# GitNexus Integration

GitNexus is integrated in this repo as a code-intelligence layer for:

- graph search
- blast radius analysis
- change detection

It is not the source of truth for policy, standards, or service ownership.

Use it to understand the code graph faster.
Use `AGENTS.md`, local `AGENTS.md`, `.claude/context/`, `.claude/standards/`, and `.vibe/GUARDS.md` to decide what is allowed and correct.

## Phase 1: Index And MCP

Run from the monorepo root:

```bash
GITNEXUS_NO_GITIGNORE=1 npx gitnexus analyze --skills --skip-agents-md
```

Why this command:

- `GITNEXUS_NO_GITIGNORE=1`
  - bypasses `.gitignore` so GitNexus scans all service directories (each is a separate git repo and gitignored from the orchestrator root)
- `--skills`
  - lets GitNexus generate repository-aware helper skills
- `--skip-agents-md`
  - preserves this repo's curated `AGENTS.md` and `CLAUDE.md`

Add `--embeddings` to enable semantic search (slower; off by default).

Project-scoped MCP configs are committed at:

- [`.codex/config.toml`](</C:/Users/Lenovo/Documents/workspace/.codex/config.toml>)
- [`.mcp.json`](</C:/Users/Lenovo/Documents/workspace/.mcp.json>) for Claude Code project-local MCP config on Windows

Because GitNexus is now installed locally in this repo, both configs point to the local binary:

```toml
[mcp_servers.gitnexus]
command = "cmd"
args = ["/c", ".\\node_modules\\.bin\\gitnexus.cmd", "mcp"]
```

This repo also includes a Claude Code project-local MCP config:

```json
{
  "mcpServers": {
    "gitnexus": {
      "command": "cmd",
      "args": ["/c", ".\\node_modules\\.bin\\gitnexus.cmd", "mcp"]
    }
  }
}
```

If you prefer global Claude Code setup instead of project-local config, GitNexus documents this Windows command:

```bash
claude mcp add gitnexus -- cmd /c npx -y gitnexus@latest mcp
```

The repo-local configs are preferred here because they avoid repeated package resolution and use the installed repo-local binary directly.

## Phase 2: Operational Use

Use GitNexus for repo understanding and risk analysis, especially in:

- `authentication-api`
- `transaction-service`
- `userdata-api`
- `account-service`
- `connector-service`

Recommended usage pattern:

1. `query`
   - start broad when you need to find the relevant process or symbol cluster
2. `context`
   - inspect the 360-degree symbol view before changing shared logic
3. `impact`
   - check blast radius before editing contracts, auth, queues, jobs, or payment flows
4. `detect_changes`
   - use after implementation and before review to understand affected processes and risk

## What GitNexus Should Be Used For Here

- tracing call chains and process flow
- finding upstream and downstream dependencies
- identifying hidden coupling before edits
- checking blast radius of DTO, state-machine, auth, and provider changes
- mapping changed lines to affected processes during review

## What GitNexus Should Not Replace

- local `AGENTS.md`
- `.vibe/GUARDS.md`
- `.claude/context/`
- `.claude/standards/`
- exact code reading in high-risk flows
- tests, rollout planning, and reviewer judgment

## Phase 3: Hooks

If you use Claude Code locally, GitNexus can register Claude hooks as part of `gitnexus analyze`.

For this repo, treat those hooks as optional local runtime helpers only.

Acceptable hook behavior:

- nudge the operator toward the relevant symbols or processes before edits
- surface GitNexus context during review or change analysis
- refresh index state after meaningful code changes

Unacceptable hook behavior:

- rewriting or replacing this repo's `AGENTS.md`
- overriding local service rules
- replacing review judgment with graph output
- turning repo policy into generated defaults

## Repo-Specific Guidance

Use GitNexus early in these scenarios:

- auth or permission changes
- payouts, refunds, balances, or transaction FSM changes
- migrations and backfills
- Kafka, queue, scheduler, and webhook changes
- external provider adapter or status-mapping changes
- cross-service contract work

Good review sequence:

1. read user story and local rules
2. use `query` or `context` to locate the real process
3. implement
4. run local tests and validation
5. run `detect_changes`
6. run `impact` on key shared symbols if risk is non-trivial
7. send to independent reviewer harness or reviewer role

## Notes

- This repo is a monorepo, so start with one root analysis rather than multiple disconnected indexes.
- If the services are ever split into separate repos, GitNexus group features become the right next step for cross-repo contract tracking.

