# /build-init - Initialize Build For A Feature

## Action

Create a versioned build folder at `.vibe/builds/<feature-slug>/v<N>/`, create the working branch in this repo, refresh code intelligence, and produce `USER_STORY.md` and `GOAL.md` for the requirement.

## Required Input

`$ARGUMENTS` format: `<feature-slug> [<TICKET>] <requirement-text>`

- `<feature-slug>` is short kebab-case (e.g. `beneficiary-detection`, `sncl-expiry`). **First token.**
- `<TICKET>` is optional. If the second token matches `^[A-Z][A-Z0-9]+-\d+` (e.g. `PROJ-123`), treat it as the ticket. Otherwise it's part of the requirement.
- `<requirement-text>` is the rest of `$ARGUMENTS`.

If `<feature-slug>` is missing, stop and ask the user.

## Steps

1. Parse `$ARGUMENTS` into `<feature-slug>`, optional `<TICKET>`, and `<requirement-text>`.
2. Resolve target folder `.vibe/builds/<feature-slug>/`:
   - if it does not exist, create it and pick `v1`
   - if it exists, find the highest `v<N>` and use `v<N+1>`
3. Create the build folder `.vibe/builds/<feature-slug>/<version>/` and these files if missing:
   - `USER_STORY.md`
   - `GOAL.md`
   - `PLAN.md` (placeholder, filled by `/build-plan`)
   - `TASKS.md` (placeholder)
   - `RECAP.md` (placeholder)
4. **Create the feature branch off the current branch.**

   This is one git repository with one `origin`. Branch in this repo only.

   - **Target branch name**:
     - if `<TICKET>` was provided → the bare ticket `<TICKET>` (e.g. `GSB2-115`)
     - else → `feature/<feature-slug>`
   - forbidden branches to commit on (enforced again at commit time): `main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`. The target branch must not resolve to a forbidden name — stop if it does.

   - **Dirty-tree awareness:** run `git status --porcelain`. If non-empty, **warn the user** (`uncommitted changes present; they will travel with the new branch — resolve manually if that is not intended`) but do not block. Never clobber working changes.
   - Switch to the target branch off the current branch (or the repo's default branch if the current branch is forbidden):
     - if `<target-branch>` already exists → `git checkout <target-branch>`
     - else → `git checkout -b <target-branch>`
   - Report the resulting branch.
5. **Refresh code intelligence**:
   - run `npx gitnexus analyze` (background or foreground; report failure but do not block)
   - update `.claude/context/builds/<feature-slug>.md` with: build slug, current version, branch name, ticket, raw requirement, init timestamp
   - if `.claude/context/builds/` does not exist, create it
   - **set the active-build pointer**: write `<feature-slug>` to `.vibe/builds/.active` so subsequent commands default to this build
6. Write the raw requirement into `USER_STORY.md` under a `Raw Request` section.
7. Dispatch a sub-agent with `model=sonnet` acting as `project-manager`:
   - read `AGENTS.md`, `.claude/agents/roles/project-manager.md`
   - fill `USER_STORY.md` with: user story, business value, acceptance criteria, impacted layers/packages, risks, recommended implementation tier, recommended reviewer path
   - fill `GOAL.md` with: problem statement, target outcome, in-scope items, out-of-scope items, success signal
   - do not write a plan or tasks here
8. Keep existing file content if the folder already exists and the user did not request a reset.

## Folder Layout

```
.vibe/builds/
  <feature-slug>/
    v1/
      USER_STORY.md
      GOAL.md
      PLAN.md
      TASKS.md
      RECAP.md
    v2/...
```

Each `v<N>` is one attempt at the feature. Re-running `/build-init` on the same slug bumps the version so prior attempts stay intact.

## Human Gate (Required At End)

When the PM sub-agent returns, **stop and ask the user**:

> `USER_STORY.md` and `GOAL.md` are written for `<feature-slug>` v<N> on branch `<branch>`. Please review both files. Do you want to proceed to `/build-plan`, or revise?

Do not auto-run `/build-plan`. Wait for explicit user approval.

## Output

Return:

- feature slug, version, target branch name
- ticket (if any)
- branch summary: the branch created or checked out, and whether the tree was dirty
- folder and files created
- gitnexus refresh status
- recommended implementation tier
- recommended reviewer path
- **next command to run (after user approval):** `/build-plan <feature-slug>`
