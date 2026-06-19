# /build-abort - Abort The Current Build

## Action

Mark a build aborted. Optionally revert the working tree (stash, not destroy). Clear the active-build pointer.

## Required Input

`$ARGUMENTS` is `<feature-slug> [--revert-branch] [reason: <text>]`.

- slug defaults to `.vibe/builds/.active`
- `--revert-branch` stashes uncommitted changes and checks out `main` (or the architect-declared base)
- `reason:` is the free-text justification recorded in `RECAP.md`

## Steps

1. Resolve target build folder (slug arg → `.active` → stop).
2. **Confirm with the user** before any side effect:

   > About to abort `<slug>/v<N>` on branch `<branch>`. This stamps `RECAP.md` as aborted and clears `.vibe/builds/.active`.
   > `--revert-branch`: yes/no — will stash uncommitted changes and check out the base branch.
   > Proceed?

3. On confirm:
   - append a section to `RECAP.md`:
     ```
     ## Aborted
     timestamp: <ISO>
     reason: <reason text>
     last_wave: <wave id or n/a>
     branch: <branch>
     ```
   - update `.claude/context/builds/<slug>.md` with `status: aborted`
   - empty or remove `.vibe/builds/.active`
4. If `--revert-branch` is set:
   - confirm the current branch is not in the forbidden list (`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`)
   - run `git stash push --include-untracked --message "build-abort:<slug>:v<N>:<timestamp>"`
   - capture the stash ref (`git stash list | head -1`)
   - check out the base branch (default `main`, or value from `PLAN.md` if architect set one)
   - tell the user the stash ref so they can recover with `git stash pop <ref>`

## Forbidden

- never `git checkout .`, `git reset --hard`, or `git clean` automatically
- never delete the build folder or its files
- never delete the working branch — leave it for the user to clean up

## Output

- abort confirmation with `<slug>/v<N>`
- stash ref (if `--revert-branch` used)
- recap path
- context file path
- branch state (current branch, stash list head)

