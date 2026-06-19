# /build-pr - Create Pull Requests Per Touched Repo

## Action

This monorepo is a workspace of independent git repos (each project + the meta repo). This command opens **one PR per nested *project* repo that received commits** in `/build-commit`. Untouched repos get no PR. The meta repo (`xuno-agentic`) is **never** PR'd — its agentic-setup commits land directly on the target branch without a pull request. Cross-links every PR in every other PR body so reviewers can navigate the set.

## Required Input

`$ARGUMENTS` is `<feature-slug> [--draft]` (optional, defaults to `.vibe/builds/.active` → latest active build).

- `--draft` opens every PR in draft mode
- if `/build-review` produced any non-blocking findings, **default to `--draft` even without the flag**

## Preconditions

- `/build-commit` landed at least one commit in at least one repo on the target branch
- the target branch in each touched repo is not in the forbidden list
- `gh` CLI is available and authenticated for `github.com/xuno-inc`

## Forbidden Source Branches — Hard Stop (Per Repo)

In **every** repo the command attempts to PR from, the head branch must not be:

`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`

Stop if any touched repo violates this.

## Repository Layout

- Meta repo (`xuno-agentic`): GitHub repo `xuno-inc/xuno-agentic` — owns the agentic setup. **Excluded from PR creation** (committed-only, never PR'd).
- Project repos: each is `xuno-inc/<project-name>` with `<project>/.git` and `<project>/origin`
- Per-project PR templates exist for `xuno-webapp`, `xuno-admin`, `xunoapp`. Backend services use the fallback below.

## Meta Repo Exclusion — Hard Rule

The meta repo `xuno-agentic` is **never** opened as a PR by this command, even when it has new commits on the target branch. Its agentic-setup changes (`.claude/**`, `.vibe/**`, root configs) stay on the branch as direct commits. Every step below that enumerates "touched repos" means **project repos only** — skip `xuno-agentic` in detection, the human gate, PR creation, and cross-linking.

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. Parse `--draft` from `$ARGUMENTS`.
3. Capture `<target-branch>` = meta-repo current branch.
4. **Detect which repos have new commits on `<target-branch>`** (versus their default base):
   - for each **project repo** (NOT the meta repo `xuno-agentic` — it is excluded from PRs): `git -C <repo> log <base>..HEAD --oneline` where `<base>` is the repo's default branch (typically `main`; from `PLAN.md` if architect declared a non-default base for a repo)
   - keep only repos with at least one commit
   - if no project repo has new commits → stop with "nothing to PR"
5. **Forbidden-branch check** on each touched repo. Stop on any hit.
6. **Empty-diff guard per repo**: skip repos with no commits (they get no PR).
7. **Base-branch staleness check per repo**:
   - `git -C <repo> fetch origin <base>`
   - if `origin/<base>` is ahead, warn:

     > `<repo>`: `origin/<base>` is N commits ahead of local `<base>`. Recommend rebasing before opening the PR. Continue?

   - never auto-rebase
8. Read for PR body content (shared across all PRs):
   - `USER_STORY.md` — summary and acceptance criteria
   - `GOAL.md` — outcome and scope
   - `PLAN.md` — approach, risks, rollout
   - `TASKS.md` — changes and test notes
   - `RECAP.md` — what shipped, residual risk, reviewer verdict
9. **Human gate before opening any PR**:

   > About to open PRs in these repos on branch `<target-branch>`:
   >   1. xuno-inc/account-service (3 commits)        template: fallback
   >   2. xuno-inc/xuno-webapp (1 commit)             template: xuno-webapp/.github/pull_request_template.md
   > (meta repo xuno-agentic committed on branch, NOT PR'd)
   > Draft mode: <yes/no>. Proceed?

   Wait for approval.
10. For each touched repo, dispatch the PR flow (run sequentially so we can collect URLs and cross-link):
    - cd into the repo
    - push the branch with `-u` if it has no upstream:
      `git -C <repo> push -u origin <target-branch>`
    - locate the PR template:
      - `<repo>/.github/pull_request_template.md` if present, else fallback
    - fallback template:
      ```
      ## Summary
      <bullets from USER_STORY.md and RECAP.md scoped to this repo>

      ## Changes In This Repo
      <commits in this repo since base>

      ## Test plan
      - [ ] <bullets from TASKS.md acceptance checks for this repo>

      ## Risks & Rollout
      <bullets from PLAN.md scoped to this repo>

      ## Related PRs
      <placeholder — filled in after all PRs are opened>
      ```
    - fill template fields from the build artifacts, **scoped to this repo only** (e.g. don't list `xuno-webapp` test changes in the `account-service` PR)
    - draft the PR title per `.claude/standards/languages/git.md`:
      - ticketed branch → `<TICKET> (<type>)(<scope>): <short summary>` where scope = repo dir name
      - non-ticket → `<type>(<scope>): <short summary>`
      - keep under 70 chars
    - decide draft mode:
      - `--draft` flag → draft
      - reviewer flagged non-blocking findings → draft
      - else → ready-for-review
    - run from inside the repo dir:
      ```
      gh pr create [--draft] --title "<title>" --body "$(cat <<'EOF' ... EOF)"
      ```
      `gh` infers the GitHub repo from `<repo>/.git/config` remote
    - capture the PR URL
11. **Cross-link pass** — after all PRs are open:
    - for each PR, edit its body to replace the `Related PRs` placeholder with the full list of sibling PR URLs (project PRs only — there is no meta-repo PR)
    - use `gh pr edit <number> --body "..."` from inside the right repo
12. Append a `## Pull Requests` section to `RECAP.md` listing every PR URL.

## Forbidden Content In Any PR Title Or Body

- never include any AI attribution — no `Co-Authored-By: Claude`, `Generated with Claude`, `Created with Claude`, or `🤖 Generated` in the PR title or body
- never modify a PR template's structure beyond filling its fields
- never open a PR if `/build-review` has unresolved blocking findings

## Human Gate (Required At End)

After all PRs open, stop and ask the user:

> N PRs opened on branch `<target-branch>`:
>   <url1>  xuno-inc/account-service  (draft: yes/no)
>   <url2>  xuno-inc/xuno-webapp      (draft: yes/no)
> (meta repo xuno-agentic committed on branch, not PR'd)
> Cross-links populated. Proceed to `/build-recap`, or stop?

## Output

Return:

- list of PRs: repo, URL, title, draft mode, template path, commit count
- branch name across repos
- cross-link status
- **next command to run (after user approval):** `/build-recap <feature-slug>`

