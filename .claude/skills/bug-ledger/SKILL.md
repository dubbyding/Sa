---
name: bug-ledger
description: "Use when scaffolding or bootstrapping a bug-tracking ledger (a bugs/ directory) in a repo to record AI-introduced or AI-caught defects across sessions and tools. Examples: \"set up a bug ledger\", \"bootstrap bug tracking for this repo\", \"scaffold the bugs/ directory\", \"/bug-ledger-init\""
---

# Bug Ledger Bootstrap

Scaffold a per-tool, in-repo `bugs/` ledger so AI-introduced and AI-caught defects are tracked honestly across sessions and across tools. The ledger is committed to git; each entry carries a mandatory **Lesson** that feeds back into prompts and review checklists.

## When to Use

- The first session in a repo where you want to track AI-introduced or AI-caught defects honestly.
- The user runs `/bug-ledger-init`, or asks to "set up / bootstrap / scaffold a bug ledger."
- **Run once per repo.** This skill scaffolds the *system*; it does NOT file individual bugs. Filing a bug is a normal edit against `bugs/_template.md` once the scaffold exists.

## One-Shot Caveat

This is a **one-shot bootstrap**. Before writing anything, run the idempotency check (Step 2): if `bugs/` already exists, STOP and report — never clobber an existing ledger.

## Parameters

These arrive from `/bug-ledger-init` (or infer them from the request, falling back to defaults):

| Param | Default | Meaning |
|---|---|---|
| `TOOL_DIR_NAME` | `claude` | Subdirectory under `bugs/` holding this tool's ledger. Use `cursor`, `aider`, `gemini`, `codex`, etc. for other tools. |
| `INCLUDE_REGEN_SCRIPT` | `no` | `yes` only for Node/TS repos that would welcome a `bugs:metrics` script. `no` keeps the bootstrap portable; metrics are maintained by hand. |

## Step 1 — Read Repo Conventions First (mandatory)

Before writing a single file, read the target repo's `README.md` and any existing `AGENTS.md` / `CLAUDE.md` / `CONTRIBUTING.md` to learn its **indentation, package manager (npm/pnpm/yarn/bun), doc tone, and heading style**. The agent-guide paragraph (Step 4) and the package.json wiring (Step 5) must match what you observe.

**Repo root = the current working directory** the skill runs in (the receiving repo). Do NOT walk up to a parent or enclosing repo and do NOT recurse into sub-packages. Scaffold exactly one `bugs/` at the cwd. If the cwd looks like a workspace root with independent sub-packages, note it in the finish summary and let the operator re-run per package.

## Step 2 — Idempotency Check (before any write)

If `bugs/` already exists in the repo root: **STOP.** Report what's already there (presence of `README.md`, `_template.md`, and any `<dir>/METRICS.md` + entry count) and exit without modifying anything. Re-running is a no-op-with-report, never destructive.

## Step 3 — Create Scaffold Files

This skill bundles its payload as template assets under `templates/` (sibling to this file). Emit them with the deterministic substitution rule below — **no paraphrasing, no reformatting.**

| Source asset | Destination | Treatment |
|---|---|---|
| `templates/README.md.tmpl` | `bugs/README.md` | substitute (see rule) |
| `templates/bug-template.md` | `bugs/_template.md` | **byte-stable copy** — do NOT touch |
| `templates/METRICS.md.tmpl` | `bugs/<TOOL_DIR_NAME>/METRICS.md` | substitute (see rule) |

**Substitution rule (apply per file):**

1. **`bug-template.md` → copy byte-for-byte.** Do not scan it for tokens, do not reformat, do not "improve" it. Its YAML frontmatter is a frozen schema that peer tool dirs depend on.
2. **`*.tmpl` files:**
   a. Replace every literal `<TOOL_DIR_NAME>` with the resolved value (default `claude`).
   b. For each conditional pair, keep the branch selected by `INCLUDE_REGEN_SCRIPT` and delete the other — **markers always stripped**, never leave `{{...}}` in output:
      - `INCLUDE_REGEN_SCRIPT=yes` → keep the inner text of each `{{IF SCRIPT: … }}`, delete each `{{IF NO SCRIPT: … }}` block entirely.
      - `INCLUDE_REGEN_SCRIPT=no` → the inverse.
   c. Write to the destination with the `.tmpl` suffix dropped.

The only placeholders that may appear in `templates/` are `<TOOL_DIR_NAME>`, `{{IF SCRIPT: }}`, and `{{IF NO SCRIPT: }}`. If you think you need another, stop and ask — don't invent ad-hoc syntax.

The README documents the bug-file naming for future entries: `BUG-YYYY-MM-DD-NNN.md`, where `NNN` is zero-padded 3-digit, incrementing within the day from `001`.

## Step 4 — Append to the Agent Guide

Append a short "Bug ledger" section pointing at `bugs/README.md` to the receiving repo's main agent guide. **Host-file precedence:**

1. `AGENTS.md` (if it exists) → 2. else `CLAUDE.md` → 3. else `CONTRIBUTING.md` → 4. else add a "Bug ledger" heading near the bottom of `README.md`.
5. If **none** of the four exist, create `AGENTS.md` containing just the paragraph, and say so in the summary.

Paragraph to add (match the host file's heading depth and style observed in Step 1):

> ## Bug ledger
>
> `bugs/` at the repo root is a per-tool, append-mostly record of defects introduced, detected, or resolved during work in this repo. The discipline is documented in [`bugs/README.md`](./bugs/README.md). Short version: when a bug escapes a session (caught in CI, by a reviewer, by the user, or in the next session), the agent that introduced or detected or resolved it must file or update a `BUG-YYYY-MM-DD-NNN.md` entry **in the same session as the discovery** and update the matching `METRICS.md` totals. Every entry has a "Lesson" section that informs the agent prompts and review checklists going forward.

## Step 5 — Optional Regen Script (only if INCLUDE_REGEN_SCRIPT=yes)

Skip this step entirely when `INCLUDE_REGEN_SCRIPT=no`.

When `yes`:
- Copy `templates/regen-bug-metrics.ts` → `scripts/regen-bug-metrics.ts`.
- Add a `"bugs:metrics"` entry to the `scripts` block of `package.json`:
  ```json
  "scripts": {
    "bugs:metrics": "tsx scripts/regen-bug-metrics.ts"
  }
  ```
- **No new dependencies.** Use only Node built-ins (the bundled script already does). Pick an already-present runner: prefer `tsx`; else `node --experimental-strip-types` (Node 22+); else `ts-node`. If none is available, rename the asset to `scripts/regen-bug-metrics.mjs` (plain JS — strip the `: type` annotations) and wire `"bugs:metrics": "node scripts/regen-bug-metrics.mjs"`.
- Guards: if there is no `package.json`, **skip the script and warn** (don't create a stray `scripts/`). If a `bugs:metrics` script already exists, **don't overwrite** — warn and leave it.

## Step 6 — STOP. Do Not Commit.

Hard rules — non-negotiable:

- **Don't commit, don't push, don't open a PR.** Hand the diff back to the operator for review.
- **Don't backfill** historical bugs from git history — the ledger starts fresh from today.
- **Don't add CI enforcement** of the ledger. Today the discipline is honour-system; CI is a separate decision.
- **Don't alter `_template.md`'s frontmatter shape.** Other tools adopting this pattern in peer dirs depend on the schema staying stable.
- The **"Lesson" section is mandatory** on every filed entry (documented in the README + template) — if a future filer can't articulate a lesson, the bug doesn't belong in the ledger.

## Finish Summary

Report:
- Which files you created (full paths).
- Which agent guide you appended to (and which one you picked + why), or that you created `AGENTS.md` as a fallback.
- Whether you generated the regen script (and which runner you wired, or why you skipped/downgraded it).
- The resolved `TOOL_DIR_NAME`.
- Anything in the receiving repo that surprised you and might affect how the operator runs this discipline (e.g. "this repo uses Bun, so I wired `bun run bugs:metrics`"; or "workspace root — re-run per package").
- The explicit handoff: **review the diff and commit when ready.**

## What Counts as a Bug Worth Filing

So the scaffolded README and the filing agent agree on signal vs noise:

- **File it:** shipped (committed) code or content that was wrong; a bug found in code from a previous session even if you didn't write it; an introduced-and-resolved-in-one-session bug only if it took non-trivial back-and-forth or risked shipping.
- **Don't file it:** a typo fixed in the same edit; a compiler-caught type error fixed next iteration; a draft mistake the reviewer catches before commit; lint nits, style preferences, or speculative "could be cleaner" notes.

The point is to track what *escapes* — things that, but for some catch, would have shipped wrong. In-session noise buries the signal.

