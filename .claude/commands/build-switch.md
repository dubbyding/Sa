# /build-switch - Switch The Active Build

## Action

Set the active-build pointer at `.vibe/builds/.active`. The other build commands default to this pointer when no slug arg is given.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (required) or the literal `list`.

## Steps

1. If `$ARGUMENTS` is empty or `list`:
   - print every slug under `.vibe/builds/` with its latest version, branch (from `.claude/context/builds/<slug>.md`), and last-modified time
   - tell the user to re-run `/build-switch <slug>` with a slug
   - stop
2. Confirm `.vibe/builds/<slug>/` exists. If not, stop with an error.
3. Write the slug to `.vibe/builds/.active` (one line, no trailing newline).
4. Read the slug's recorded branch from `.claude/context/builds/<slug>.md`.
5. Compare the recorded branch with the current `git branch --show-current`:
   - if they match → all good
   - if they differ → warn the user explicitly:

     > Active build is `<slug>` on branch `<recorded-branch>`, but current branch is `<current-branch>`. Run `git checkout <recorded-branch>` before continuing the pipeline. Not switching automatically.

## Forbidden

- never auto-checkout the recorded branch (could lose uncommitted work)
- never modify any file under `.vibe/builds/<slug>/` other than `.active`

## Output

- new active slug
- recorded branch
- current branch
- branch advisory (match / mismatch)

