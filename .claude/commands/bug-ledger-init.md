# /bug-ledger-init - Bootstrap A Bug Ledger

## Action

Scaffold a per-tool `bugs/` ledger at the repo root so AI-introduced and AI-caught defects are tracked honestly across sessions and tools. One-shot — run once per repo. Creates `bugs/README.md`, `bugs/_template.md`, and `bugs/<tool-dir>/METRICS.md`, appends a "Bug ledger" paragraph to the repo's main agent guide, and (optionally) wires a metrics-regeneration script. Stops without committing — hands back the diff for review.

All scaffolding logic, template substitution, agent-guide selection, idempotency, and the stop-don't-commit discipline live in the **`bug-ledger` skill**. This command only parses parameters and invokes it.

## Required Input

`$ARGUMENTS` format: `[<tool-dir>] [--regen-script]` — both optional.

- `<tool-dir>` — the first non-flag token, lowercase/kebab-case. Sets `TOOL_DIR_NAME` (the subdirectory under `bugs/` for this tool's ledger). Default `claude`. Use `cursor`, `aider`, `gemini`, `codex`, etc. for other tools.
- `--regen-script` — optional flag, anywhere in `$ARGUMENTS`. Present → `INCLUDE_REGEN_SCRIPT=yes` (emit `scripts/regen-bug-metrics.ts` + a `bugs:metrics` package.json script). Absent → `no` (metrics maintained by hand; keeps the bootstrap portable). Only meaningful in a Node/TS repo.

No required arguments — the command is valid with zero args (both parameters have defaults).

## Steps

1. Parse `$ARGUMENTS`:
   - `TOOL_DIR_NAME` = first non-flag token, or `claude` if none.
   - `INCLUDE_REGEN_SCRIPT` = `yes` if `--regen-script` is present, else `no`.
2. If `--regen-script` was passed but the repo has no `package.json`, warn the user that the script will be skipped (the skill enforces this guard too).
3. **Invoke the `bug-ledger` skill**, passing the resolved `TOOL_DIR_NAME` and `INCLUDE_REGEN_SCRIPT`. The skill owns all scaffolding, substitution, the agent-guide append, idempotency (stop-if-`bugs/`-exists), and the STOP-don't-commit discipline. Do not duplicate that logic here.

## Output

Relay the skill's finish summary:

- the files created (full paths),
- which agent guide was appended to (and why), or that `AGENTS.md` was created as a fallback,
- whether the regen script was generated (and the runner wired) or skipped,
- the resolved `TOOL_DIR_NAME`,
- anything surprising about the receiving repo,
- and the handoff: **review the diff and commit when ready** (this command never commits, pushes, or opens a PR).

