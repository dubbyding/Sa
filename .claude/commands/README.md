# Commands

Repository-local Claude commands live here.

Each command does one thing. Build pipeline is feature-versioned: `.vibe/builds/<feature-slug>/v<N>/`. Every command ends with a **human gate** — the next phase never auto-runs.

## Build Pipeline

Run in order. Each step waits for explicit user approval before the next.

1. `/build-init <feature-slug> [<TICKET>] <requirement>` — create `.vibe/builds/<slug>/v<N>/`, create or check out the working branch (never on a forbidden branch), refresh GitNexus, write `USER_STORY.md` + `GOAL.md` via a `sonnet` PM sub-agent.
2. `/build-plan [<feature-slug>]` — dispatch `architect` (opus). Writes `PLAN.md` + `TASKS.md` with difficulty, role, model, parallel groups with disjoint files, verify commands per stack, branching strategy. Asks user for parallel cap if proposed groups exceed default `4`.
3. `/build-execute [<feature-slug>]` — dispatch implementer sub-agents per task (haiku/sonnet/opus). Each sub-agent updates `TASKS.md` status before and after. After each task: run stack build+test, then dispatch reviewer per `.claude/agents/rules/review-routing-rules.md`. Pause after each wave.
4. `/build-review [<feature-slug>]` — refresh GitNexus, then run a final cross-cutting review per `.claude/agents/rules/review-routing-rules.md`. Gates commit.
5. `/build-commit [<feature-slug>]` — each project (`account-service`, `xuno-webapp`, ...) is its own git repo with its own GitHub remote. Commits per nested repo that changed, plus one in the meta repo for the agentic root. Untouched repos get no commit. Lazily creates the feature branch in each project repo. Forbidden-branch hard stop per repo. Secret scan per repo. Commits are subject-only — no body, no `Co-Authored-By` (or any) trailer, no AI attribution (lone exception: a required `BREAKING CHANGE:` footer).
6. `/build-pr [<feature-slug>] [--draft]` — opens one PR per nested repo that received commits. Untouched repos get no PR. Uses each repo's `.github/pull_request_template.md` when present, fallback otherwise. Cross-links every PR in every other PR body. Auto-draft when reviewer flagged any non-blocking findings. No AI attribution in commits or PR body.
7. `/build-recap [<feature-slug>]` — refresh GitNexus, finalize `RECAP.md`, and update `.claude/context/builds/<slug>.md` so `v<N+1>` and other future builds can reference this work.

Utility commands (use any time, no fixed sequence):

- `/build-status [<slug>]` — pure read. Print active build, all builds, per-task status, current wave, blockers.
- `/build-switch <slug>|list` — set `.vibe/builds/.active`. `list` enumerates all slugs.
- `/build-abort [<slug>] [--revert-branch] [reason: <text>]` — mark build aborted, optionally stash + check out base. Never destructive.
- `/build-replan [<slug>] reason: <text>` — architect (opus) revises `PLAN.md`+`TASKS.md` without bumping the version folder. Done tasks frozen.
- `/build-doc <slug> <task-id>` — haiku sub-agent writes the per-task implementation doc at `.vibe/builds/<slug>/v<N>/docs/T<id>.md` (ticket header + AC pass/fail + tech body). Read-only on sources; only writes the doc + `docs/INDEX.md`.

Reference:

- `/build-help` — print every build command and the sequence to run them. No side effects.

## Active Build Pointer

`/build-init` writes the slug to `.vibe/builds/.active`. Other commands default to this when no slug arg is given. `/build-switch` changes it; `/build-recap` clears it on completion.

## Forbidden Branches (Hard Stop)

`/build-commit` and `/build-pr` refuse to operate on:

`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`

`/build-init` creates a feature branch off the current branch so the build never has to deal with this.

## Folder Layout

```
.vibe/builds/
  <feature-slug>/
    v1/
      USER_STORY.md GOAL.md PLAN.md TASKS.md RECAP.md
      tasks/
        T1.status.md   # owned by the sub-agent that ran T1
        T2.status.md
        ...
    v2/...
```

Each `v<N>` is one attempt at the feature. Re-running `/build-init` on the same slug bumps the version so prior attempts stay intact.

`TASKS.md` is the architect's plan (read-only after `/build-plan`). Per-task state lives in `tasks/T<id>.status.md` so concurrent sub-agents don't race on a shared file.

## Context Layout

```
.claude/context/builds/
  INDEX.md                  # one line per build, status + branch + date
  <feature-slug>.md         # canonical reference for v<N+1> and related work
```

## Parallel Cap

`/build-plan` proposes parallel waves. Default cap = `4` concurrent sub-agents per wave. If the plan needs more, the command pauses and asks the user to choose the cap (4 / 6 / 8 / custom).

## Routing References

- `.claude/agents/rules/routing-rules.md` — work tier selection (junior / mid / lead / architect)
- `.claude/agents/rules/review-routing-rules.md` — reviewer harness selection
- `.claude/agents/roles/` — role definitions (architect, lead, mid, junior, reviewer, project-manager)
- `.claude/standards/languages/git.md` — commit and PR title style (used by `/build-commit` and `/build-pr`)

