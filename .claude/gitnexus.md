# GitNexus Integration

GitNexus is integrated in this repo as a code-intelligence layer for:

- graph search
- blast radius analysis
- change detection

It is not the source of truth for policy, standards, or layer ownership.

Use it to understand the code graph faster.
Use `AGENTS.md`, `.claude/context/`, `.claude/standards/`, and `.vibe/GUARDS.md` to decide what is allowed and correct.

## Phase 1: Index And MCP

Run from the repo root:

```bash
npx gitnexus analyze --skills --skip-agents-md
```

Why this command:

- `--skills`
  - lets GitNexus generate repository-aware helper skills
- `--skip-agents-md`
  - preserves this repo's curated `AGENTS.md` and `CLAUDE.md`

Add `--embeddings` to enable semantic search (slower; off by default).

Project-scoped MCP config is committed at `.mcp.json` for Claude Code project-local MCP config.

The config invokes GitNexus through a generic, cross-platform command:

```json
{
  "mcpServers": {
    "gitnexus": {
      "command": "npx",
      "args": ["gitnexus", "mcp"]
    }
  }
}
```

If you prefer global Claude Code setup instead of project-local config, GitNexus documents this cross-platform command:

```bash
claude mcp add gitnexus -- npx -y gitnexus@latest mcp
```

The repo-local config is preferred here because it keeps GitNexus setup committed and consistent for everyone working in the repo.

## Phase 2: Operational Use

Use GitNexus for repo understanding and risk analysis, especially across these layers under `com.rajmaharjan`:

- `ble`
- `connection`
- `routing`
- `channel`
- `security`
- `audio`
- `serialization`

Recommended usage pattern:

1. `query`
   - start broad when you need to find the relevant process or symbol cluster
2. `context`
   - inspect the 360-degree symbol view before changing shared logic
3. `impact`
   - check blast radius before editing protocol messages, auth/crypto, BLE/channel state, or routing flows
4. `detect_changes`
   - use after implementation and before review to understand affected processes and risk

## What GitNexus Should Be Used For Here

- tracing call chains and process flow
- finding upstream and downstream dependencies
- identifying hidden coupling before edits
- checking blast radius of protocol message, state-machine, auth/crypto, and BLE/channel changes
- mapping changed lines to affected processes during review

## What GitNexus Should Not Replace

- `AGENTS.md`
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
- overriding layer rules
- replacing review judgment with graph output
- turning repo policy into generated defaults

## Repo-Specific Guidance

Use GitNexus early in these scenarios:

- auth or permission changes
- security/crypto, key handling, or pairing changes
- BLE connection, routing, or channel state-machine changes
- migrations and persistence/schema changes
- background-service, scheduler, or serialization/protocol changes
- cross-layer or protocol contract work

Good review sequence:

1. read user story and repo rules
2. use `query` or `context` to locate the real process
3. implement
4. run local tests and validation
5. run `detect_changes`
6. run `impact` on key shared symbols if risk is non-trivial
7. send to independent reviewer harness or reviewer role

## Notes

- This is a single repo with one Android application module, so run one analysis at the root.
