# /build-init - Initialize Build For A Feature

## Action

Create a versioned build folder at `.vibe/builds/<feature-slug>/v<N>/`, create the working branch, refresh code intelligence, and produce `USER_STORY.md` and `GOAL.md` for the requirement.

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
4. **Base every project repo off fresh `staging`, then switch to the feature branch.**

   - **Target branch name** (used identically in the meta repo and every project repo):
     - if `<TICKET>` was provided → the bare ticket `<TICKET>` (e.g. `GSB2-115`)
     - else → `feature/<feature-slug>`
   - forbidden source branches to commit on (applies to every repo, enforced again at commit time): `main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`. The target branch must not resolve to a forbidden name — stop if it does.

   - **Per project repo** (`account-service`, `authentication-api`, `couponcode-service`, `notification-service`, `transaction-service`, `userdata-api`, `connector-service`, `web-app`, `admin-app`, `mobile-app`) — each is an independent git repo with its own `origin`. For each in turn:
     1. **Dirty-tree guard (hard skip):** run `git -C <project> status --porcelain`. If non-empty, **do not touch this repo** — warn the user (`<project>: uncommitted changes, skipping staging reset; resolve manually`) and move on. Never clobber working changes.
     2. `git -C <project> fetch origin staging`
     3. If the repo has no `staging` branch (local or `origin/staging`), warn (`<project>: no staging branch, skipped`) and move on — do not invent one.
     4. `git -C <project> checkout staging`
     5. `git -C <project> pull --ff-only origin staging` (fast-forward only; if it cannot fast-forward, warn and leave staging as-is rather than creating a merge commit)
     6. Switch to the target branch off the updated staging:
        - if `<target-branch>` already exists in that repo → `git -C <project> checkout <target-branch>`
        - else → `git -C <project> checkout -b <target-branch>` (branches off the just-pulled `staging`)
     7. Report the resulting branch per repo.

   - **Meta repo (`agentic-meta`):** its base is its own default branch (`main`), not `staging`. If the current branch is forbidden, `git checkout -b <target-branch>`; if `<target-branch>` already exists, check it out instead. (Do not run the staging flow against the meta repo.)

   - Summarize at the end: which repos were moved to `<target-branch>`, which were skipped (dirty or no-staging), and the meta-repo branch.
5. **Refresh code intelligence**:
   - run `npx gitnexus analyze` (background or foreground; report failure but do not block)
   - update `.claude/context/builds/<feature-slug>.md` with: build slug, current version, branch name, ticket, raw requirement, init timestamp
   - if `.claude/context/builds/` does not exist, create it
   - **set the active-build pointer**: write `<feature-slug>` to `.vibe/builds/.active` so subsequent commands default to this build
6. Write the raw requirement into `USER_STORY.md` under a `Raw Request` section.
7. Dispatch a sub-agent with `model=sonnet` acting as `project-manager`:
   - read `AGENTS.md`, `.claude/agents/roles/project-manager.md`, nearest local `AGENTS.md` once the impacted area is known
   - fill `USER_STORY.md` with: user story, business value, acceptance criteria, impacted services, risks, recommended implementation tier, recommended reviewer path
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
- **per-repo branch summary**: which project repos were re-based off fresh `staging` and switched to `<target-branch>`, which were skipped (dirty tree or no `staging` branch), and the meta-repo branch
- folder and files created
- gitnexus refresh status
- recommended implementation tier
- recommended reviewer path
- **next command to run (after user approval):** `/build-plan <feature-slug>`

