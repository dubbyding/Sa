# /build-status - Show Current Build State

## Action

Pure read. Print the active build, all builds, and per-task status. No side effects.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (optional). If absent, show the build pointed at by `.vibe/builds/.active`. If neither is set, list all builds and stop.

## Steps

1. Read `.vibe/builds/.active` if present.
2. Determine target slug:
   - `$ARGUMENTS` if set → target
   - else `.active` content → target
   - else → no target, list all builds and exit
3. For the target slug:
   - list versions (`v1`, `v2`, ...) and which is latest
   - read `.claude/context/builds/<slug>.md` for branch, ticket, init timestamp, status
   - read `TASKS.md` and every `tasks/T<id>.status.md` in the latest version
   - print a status table:
     ```
     id | difficulty | role | model | status | attempts | verify | reviewer | security
     ```
   - identify the current wave (first `parallel_group` with any task not `done`/`escalated`)
   - list blockers and escalations with their notes
4. Always also print a global summary of all builds:
   - one row per slug: latest version, branch (from context file), last-modified time, count of `done`/`pending`/`blocked`/`escalated` tasks

## Output

- active slug (from `.active`)
- target slug (if different from active)
- version, branch, ticket
- task status table
- current wave
- escalations and blockers
- suggested next command (e.g. `/build-execute` if wave has pending, `/build-review` if all done, `/build-replan` if escalations)
- global summary across all slugs

