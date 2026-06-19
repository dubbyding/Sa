# /build-pr - Create The Pull Request

## Action

This is one git repository with one `origin`. This command opens **one pull request** for the build's working branch against the base branch.

## Required Input

`$ARGUMENTS` is `<feature-slug> [--draft]` (optional, defaults to `.vibe/builds/.active` → latest active build).

- `--draft` opens the PR in draft mode
- if `/build-review` produced any non-blocking findings, **default to `--draft` even without the flag**

## Preconditions

- `/build-commit` landed at least one commit on the target branch
- the target branch is not in the forbidden list
- `gh` CLI is available and authenticated

## Forbidden Source Branch — Hard Stop

The head branch must not be:

`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`

Stop if it is.

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. Parse `--draft` from `$ARGUMENTS`.
3. Capture `<target-branch>` = `git branch --show-current`.
4. **Confirm there are new commits on `<target-branch>`** (versus the base):
   - `git log <base>..HEAD --oneline` where `<base>` is the repo's default branch (typically `main`; from `PLAN.md` if architect declared a non-default base)
   - if there are no new commits → stop with "nothing to PR"
5. **Forbidden-branch check** on the head branch. Stop on a hit.
6. **Base-branch staleness check**:
   - `git fetch origin <base>`
   - if `origin/<base>` is ahead, warn:

     > `origin/<base>` is N commits ahead of local `<base>`. Recommend rebasing before opening the PR. Continue?

   - never auto-rebase
7. Read for PR body content:
   - `USER_STORY.md` — summary and acceptance criteria
   - `GOAL.md` — outcome and scope
   - `PLAN.md` — approach, risks, rollout
   - `TASKS.md` — changes and test notes
   - `RECAP.md` — what shipped, residual risk, reviewer verdict
8. **Human gate before opening the PR**:

   > About to open a PR on branch `<target-branch>` → `<base>` (N commits).
   > Template: `<.github/pull_request_template.md or fallback>`. Draft mode: <yes/no>. Proceed?

   Wait for approval.
9. Open the PR:
   - push the branch with `-u` if it has no upstream:
     `git push -u origin <target-branch>`
   - locate the PR template:
     - `.github/pull_request_template.md` if present, else the fallback below
   - fallback template:
     ```
     ## Summary
     <bullets from USER_STORY.md and RECAP.md>

     ## Changes
     <commits since base>

     ## Test plan
     - [ ] <bullets from TASKS.md acceptance checks>

     ## Risks & Rollout
     <bullets from PLAN.md>
     ```
   - fill template fields from the build artifacts
   - draft the PR title per `.claude/standards/languages/git.md`:
     - ticketed branch → `<TICKET> (<type>)(<scope>): <short summary>` where scope = the primary changed layer/package
     - non-ticket → `<type>(<scope>): <short summary>`
     - keep under 70 chars
   - decide draft mode:
     - `--draft` flag → draft
     - reviewer flagged non-blocking findings → draft
     - else → ready-for-review
   - run:
     ```
     gh pr create [--draft] --title "<title>" --body "$(cat <<'EOF' ... EOF)"
     ```
   - capture the PR URL
10. Append a `## Pull Request` section to `RECAP.md` with the PR URL.

## Forbidden Content In The PR Title Or Body

- never include any AI attribution — no `Co-Authored-By: Claude`, `Generated with Claude`, `Created with Claude`, or `🤖 Generated` in the PR title or body
- never modify a PR template's structure beyond filling its fields
- never open a PR if `/build-review` has unresolved blocking findings

## Human Gate (Required At End)

After the PR opens, stop and ask the user:

> PR opened on branch `<target-branch>`:
>   <url>  (draft: yes/no)
> Proceed to `/build-recap`, or stop?

## Output

Return:

- PR: URL, title, draft mode, template path, commit count
- branch name
- **next command to run (after user approval):** `/build-recap <feature-slug>`
