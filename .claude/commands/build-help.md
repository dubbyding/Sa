# /build-help - List All Build Commands

## Action

Print the full build pipeline: every command, what it does, what model it uses, and the order to run them. No sub-agent dispatch, no file changes — pure reference output.

## Required Input

None. `$ARGUMENTS` is ignored.

## Steps

1. Print the pipeline overview block below verbatim.
2. Print the forbidden branches block.
3. Print the folder layout block.
4. Print the parallel cap rule.
5. Print the human gates rule.
6. End.

## Output To Print

```
Build Pipeline — run in order, each step waits for human approval

  1. /build-init <feature-slug> [<TICKET>] <requirement>
       create .vibe/builds/<slug>/v<N>/, create branch, refresh GitNexus,
       write USER_STORY.md + GOAL.md via sonnet PM sub-agent
       → next: /build-plan

  2. /build-plan [<feature-slug>]
       architect (opus) writes PLAN.md + TASKS.md with difficulty,
       role, model, parallel groups (disjoint files), verify commands,
       branching strategy. Asks for parallel cap if proposed > 4.
       → next: /build-execute

  3. /build-execute [<feature-slug>]
       dispatch implementer sub-agents per task (haiku/sonnet/opus).
       Each writes its own status file under tasks/T<id>.status.md
       (no shared-file race). Per task: stack build+test → reviewer →
       security-review for high-risk paths. Retry budget 3 attempts,
       then escalates tier. Pauses after each wave.
       → next: /build-review

  4. /build-review [<feature-slug>]
       refresh GitNexus, then final cross-cutting review per
       review-routing-rules.md. Gates commit.
       → next: /build-commit

  5. /build-commit [<feature-slug>]
       Each project (account-service, xuno-webapp, ...) is its own
       git repo with its own GitHub remote. Commits per nested repo
       that changed, plus one in the meta repo for agentic root
       (.claude/**, .vibe/**, root configs). Untouched repos get no
       commit. Lazily creates the feature branch in each project
       repo. Forbidden-branch hard stop per repo. Secret scan per
       repo. Commits are subject-only — no body, no Co-Authored-By
       (or any) trailer, no AI attribution (lone exception: a
       required BREAKING CHANGE: footer).
       → next: /build-pr

  6. /build-pr [<feature-slug>] [--draft]
       opens one PR per nested repo that received commits (skips
       untouched repos). Uses each repo's
       .github/pull_request_template.md when present; fallback
       otherwise. Cross-links every PR in every other PR body.
       Auto-draft when reviewer flagged non-blocking findings.
       No AI attribution in commits or PR body.
       → next: /build-recap

  7. /build-recap [<feature-slug>]
       refresh GitNexus, finalize RECAP.md, update
       .claude/context/builds/<slug>.md + INDEX.md so v<N+1> and
       future builds can reference this work.
       → pipeline complete

Utility commands (any time, no sequence):

  /build-status [<slug>]
       pure read. Print active build, all builds, per-task status,
       current wave, blockers, escalations. No side effects.

  /build-switch <slug>|list
       set the active-build pointer at .vibe/builds/.active so other
       build commands default to this slug. `list` prints all slugs.

  /build-abort [<slug>] [--revert-branch] [reason: <text>]
       mark a build aborted in RECAP.md, clear .active. With
       --revert-branch, stashes uncommitted changes and checks out
       the base branch. Never destroys work.

  /build-replan [<slug>] reason: <text>
       re-engage architect (opus) mid-execute to revise PLAN.md +
       TASKS.md without bumping the version folder. Snapshots prior
       revision as PLAN.v<N>.r<R>.md. Done tasks are frozen.

  /build-doc <slug> <task-id>
       haiku sub-agent writes the per-task implementation doc at
       .vibe/builds/<slug>/v<N>/docs/T<id>.md. Hybrid format: ticket
       header (status, AC pass/fail) + tech body (files touched,
       decisions, tests, follow-ups, commits, PR link). Read-only on
       source files; only writes the doc + docs/INDEX.md entry.
       Run after a task reaches status: done. No auto-trigger.

  /build-help
       this command — lists every build command and the sequence

Difficulty → Role → Model
  easy   → junior-implementer → haiku
  medium → mid-implementer    → sonnet
  hard   → lead-engineer      → opus

Forbidden branches (hard stop in /build-commit and /build-pr):
  main, master, dev, develop, qa, staging, stage, prod, production,
  uat, release, release/*, hotfix/*

/build-init creates feature/<slug> or <TICKET>-<slug> so the build
never operates on a forbidden branch.

Folder layout:
  .vibe/builds/<feature-slug>/v<N>/
    USER_STORY.md  GOAL.md  PLAN.md  TASKS.md  RECAP.md
    tasks/
      T<id>.status.md   per-task state (sub-agent owns its own file)

  .claude/context/builds/
    INDEX.md            one line per build
    <feature-slug>.md   canonical reference for v<N+1>

Parallel cap:
  default = 4 concurrent sub-agents per wave
  /build-plan asks for a custom cap if the plan needs more

Human gates:
  every step ends with a confirmation prompt — the next phase
  never auto-runs. To resume after a pause, run the named next
  command.

Active build pointer:
  /build-init writes the slug to .vibe/builds/.active. Other
  commands default to this when no slug arg is given. Switch with
  /build-switch. Recap clears it on completion.

Routing references:
  .claude/agents/rules/routing-rules.md         tier selection
  .claude/agents/rules/review-routing-rules.md  reviewer harness
  .claude/agents/roles/                         role definitions
  .claude/standards/languages/git.md            commit / PR title style
```

## Output

Return only the printed reference block above. Do not modify any files.

