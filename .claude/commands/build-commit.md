# /build-commit - Commit The Build (Per Nested Repo + Agentic Root)

## Action

Each project under this monorepo is its own git repository with its own GitHub remote (`account-service`, `xuno-webapp`, etc.). The repo root (`xuno-agentic`) is also its own git repo and holds the agentic setup (`.claude/`, `.vibe/`, root configs).

This command commits per project repo that changed, **plus** one commit in the meta repo for the agentic root if it changed. Untouched repos are not touched.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (optional, defaults to `.vibe/builds/.active` → latest active build).

## Preconditions

- `/build-review` ran and approved, or findings explicitly accepted
- working tree contains the build's changes (in any of the nested repos or the meta repo)
- no secrets in any of the diffs

## Repository Layout

- **Meta repo** (`xuno-agentic`): owns `.claude/**`, `.vibe/**`, `AGENTS.md`, `CLAUDE.md`, root configs
- **Project repos** (each a full git repo with its own `origin`):
  - Spring services: `account-service`, `authentication-api`, `couponcode-service`, `notification-service`, `transaction-service`, `userdata-api`
  - TypeScript: `Xonnector`, `xuno-webapp`, `xuno-admin`
  - Mobile: `xunoapp`

There are no submodules. Each repo's history is independent.

## Forbidden Branches — Hard Stop (Per Repo)

In **every** repo touched (meta or project), the current branch **must not** be:

`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`

If a project repo is currently on a forbidden branch when this command needs to commit there, the command will create a new feature branch off the current branch using the same name as the meta-repo feature branch. The user is told before this happens.

## Target Branch Naming

The build uses the **same branch name across all touched repos** so cross-repo coordination is easy to find.

- meta-repo branch was set by `/build-init` (e.g. `XUNO-123-beneficiary-detection` or `feature/beneficiary-detection`)
- `<target-branch>` = the meta repo's current branch name
- each project repo touched will be moved to `<target-branch>` (created if missing) before committing

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. Confirm meta-repo current branch is not in the forbidden list. Stop if forbidden.
3. Capture `<target-branch>` = `git -C <repo-root> branch --show-current`.
4. Read context: `USER_STORY.md`, `RECAP.md`, `TASKS.md`.
5. **Empty-diff guard across all repos**:
   - run `git -C <repo-root> status --porcelain` (meta)
   - run `git -C <repo-root>/<project> status --porcelain` for every project dir listed above
   - if every output is empty, stop and tell the user there is nothing to commit
6. **Pre-stage secret scan across all repos — hard stop on any hit**:
   - filename block list (applied to every changed path in every repo): `.env`, `.env.*` (except `.env.example`), `*.pem`, `*.p12`, `*.pfx`, `*.keystore`, `*.jks`, `*.key`, `id_rsa`, `id_dsa`, `id_ecdsa`, `id_ed25519`, `credentials.json`, `service-account*.json`, `*.kdbx`, `secrets.yml`, `secrets.yaml`
   - content scan in each repo:
     ```
     git -C <repo> diff HEAD | grep -iE \
       '(api[_-]?key|secret[_-]?key|access[_-]?key|private[_-]?key|client[_-]?secret|password\s*[:=]|passwd\s*[:=]|aws[_-]?(access|secret)|bearer\s+[A-Za-z0-9._-]{20,}|BEGIN [A-Z ]*PRIVATE KEY|sk_live_|pk_live_|xox[abpr]-|ghp_|gho_|github_pat_)'
     ```
   - if any hit in any repo, stop and surface matches with the repo path
   - if `gitleaks` is installed, run `gitleaks protect --no-banner` in each repo
7. **Partition the change set into commit groups**:
   - one group per **nested repo** that has changes: scope = repo's directory name (`account-service`, `xuno-webapp`, ...)
   - one group for the **meta repo** if it has changes outside any project dir (i.e. `.claude/**`, `.vibe/**`, root files): scope = `agentic`
   - if a project repo has no changes, it gets no commit
   - recommended commit order:
     1. backend services (alphabetical)
     2. shared TypeScript (`Xonnector`)
     3. frontend apps (alphabetical)
     4. mobile (`xunoapp`)
     5. meta `agentic` last
8. **Human gate before committing** — show the user the plan:

   > About to create N commits across N repos on branch `<target-branch>`:
   >   1. account-service: 4 files (in account-service/.git)
   >   2. xuno-webapp: 6 files (in xuno-webapp/.git)
   >   3. agentic: 3 files (in meta repo)
   > Proceed?

   Wait for approval. The user may skip a group, merge two groups, or abort.
9. For each project group in order:
   - check the project repo's current branch (`git -C <project> branch --show-current`)
   - if current branch is `<target-branch>` → stay
   - else if `<target-branch>` already exists in that repo → check it out (`git -C <project> checkout <target-branch>`)
   - else → tell the user: "creating `<target-branch>` in `<project>` from current branch `<X>`" and create it (`git -C <project> checkout -b <target-branch>`); refuse if `<target-branch>` resolves to a forbidden name
   - re-run the secret scan inside the project repo on the staged diff
   - dispatch a sub-agent with `model=haiku`:
     - read `.claude/standards/languages/git.md` — **source of truth**
     - stage **only** the group's files by explicit path inside the project repo (`git -C <project> add <relative paths>`)
     - never use `git add -A`, `git add .`, or `git add <dir>`
     - re-run content scan against the staged diff before committing
     - draft subject per `git.md`:
       - ticketed branch → `<TICKET> (<type>)(<scope>): <desc>` where scope = project dir name
       - non-ticket → `<type>(<scope>): <desc>`
     - subject ≤72 chars, imperative, no period
     - **subject-only**: no body, no `Co-Authored-By` (or any) trailer — the lone exception is a required `BREAKING CHANGE:` footer
     - commit subject-only (`git -C <project> commit -m "<subject>"`)
   - verify with `git -C <project> log -1 --stat`
10. After all project groups, if the `agentic` group is non-empty:
    - confirm meta-repo current branch is `<target-branch>` (it should be, since step 2 captured it from meta)
    - dispatch a sub-agent with `model=haiku` to commit in the meta repo:
      - stage only the agentic group's files by explicit path
      - draft subject with scope = `agentic`
      - commit
11. Verify every touched repo's working tree is clean (`git -C <repo> status --porcelain` empty). If anything remains, surface it to the user.

## Forbidden Content In Commits

- commits are **subject-only**: no body and no trailer of any kind (the lone exception is a required `BREAKING CHANGE:` footer)
- never add a `Co-Authored-By` trailer (including `Co-Authored-By: Claude`)
- never include `Generated with Claude`, `Created with Claude`, `🤖`, or any other AI attribution
- never amend prior commits unless the user explicitly asks
- never skip hooks (`--no-verify`, `--no-gpg-sign`)
- never push from this command — pushing is `/build-pr`'s job
- never `git add -A`, `git add .`, or `git add <dir>` in any repo — explicit paths only
- if a pre-commit hook fails on one group, fix the underlying issue and create a **new** commit for that group

## Human Gate (Required At End)

After all commits land, stop and ask the user:

> N commits landed across these repos on branch `<target-branch>`:
>   account-service@<sha1>  <subject1>
>   xuno-webapp@<sha2>      <subject2>
>   xuno-agentic@<sha3>     <subject3>
> Proceed to `/build-pr`, or stop?

## Output

Return:

- ordered list of commits: repo, SHA, scope, subject, file count
- branch name
- working tree clean check per repo
- **next command to run (after user approval):** `/build-pr <feature-slug>`

