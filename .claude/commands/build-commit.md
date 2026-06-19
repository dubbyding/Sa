# /build-commit - Commit The Build

## Action

This is one git repository with one `origin`. This command stages the build's changed files by explicit path and makes one or a few logical commits in this repo, on the working branch.

Commit scope is the changed layer/package (e.g. `ble`, `routing`, `security`, `persistence`), or `agentic` for framework files (`.claude/**`, `.vibe/**`, root config).

## Required Input

`$ARGUMENTS` is `<feature-slug>` (optional, defaults to `.vibe/builds/.active` → latest active build).

## Preconditions

- `/build-review` ran and approved, or findings explicitly accepted
- working tree contains the build's changes
- no secrets in the diff

## Forbidden Branches — Hard Stop

The current branch **must not** be:

`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`

If the repo is currently on a forbidden branch, this command will create the feature branch off the current branch using the same name `/build-init` chose (the bare ticket, or `feature/<feature-slug>`). The user is told before this happens. Refuse if the target name resolves to a forbidden name.

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. Confirm the current branch is not in the forbidden list. Stop if forbidden.
3. Capture `<target-branch>` = `git branch --show-current`.
4. Read context: `USER_STORY.md`, `RECAP.md`, `TASKS.md`.
5. **Empty-diff guard**:
   - run `git status --porcelain`
   - if the output is empty, stop and tell the user there is nothing to commit
6. **Pre-stage secret scan — hard stop on any hit**:
   - filename block list (applied to every changed path): `.env`, `.env.*` (except `.env.example`), `*.pem`, `*.p12`, `*.pfx`, `*.keystore`, `*.jks`, `*.key`, `id_rsa`, `id_dsa`, `id_ecdsa`, `id_ed25519`, `credentials.json`, `service-account*.json`, `*.kdbx`, `secrets.yml`, `secrets.yaml`
   - content scan:
     ```
     git diff HEAD | grep -iE \
       '(api[_-]?key|secret[_-]?key|access[_-]?key|private[_-]?key|client[_-]?secret|password\s*[:=]|passwd\s*[:=]|aws[_-]?(access|secret)|bearer\s+[A-Za-z0-9._-]{20,}|BEGIN [A-Z ]*PRIVATE KEY|ghp_|gho_|github_pat_)'
     ```
   - if any hit, stop and surface the matches
   - if `gitleaks` is installed, run `gitleaks protect --no-banner`
7. **Partition the change set into commit groups by changed layer/package**:
   - one group per coherent layer/package that changed: scope = that package name (e.g. `ble`, `routing`, `security`, `persistence`)
   - one group for framework files (`.claude/**`, `.vibe/**`, root config): scope = `agentic`
   - prefer one commit per scope; keep the number of commits small and logical
   - recommended commit order: app code layers first (in dependency order, lower layers before higher), then `agentic` last
8. **Human gate before committing** — show the user the plan:

   > About to create N commits on branch `<target-branch>` in this repo:
   >   1. ble: 4 files
   >   2. routing: 6 files
   >   3. agentic: 3 files
   > Proceed?

   Wait for approval. The user may skip a group, merge two groups, or abort.
9. For each group in order, dispatch a sub-agent with `model=haiku`:
   - read `.claude/standards/languages/git.md` — **source of truth**
   - stage **only** the group's files by explicit path (`git add <relative paths>`)
   - never use `git add -A`, `git add .`, or `git add <dir>`
   - re-run the content scan against the staged diff before committing
   - draft subject per `git.md`:
     - ticketed branch → `<TICKET> (<type>)(<scope>): <desc>` where scope = the changed layer/package name (or `agentic`)
     - non-ticket → `<type>(<scope>): <desc>`
   - subject ≤72 chars, imperative, no period
   - **subject-only**: no body, no `Co-Authored-By` (or any) trailer — the lone exception is a required `BREAKING CHANGE:` footer
   - commit subject-only (`git commit -m "<subject>"`)
   - verify with `git log -1 --stat`
10. After all groups, verify the working tree is clean (`git status --porcelain` empty). If anything remains, surface it to the user.

## Forbidden Content In Commits

- commits are **subject-only**: no body and no trailer of any kind (the lone exception is a required `BREAKING CHANGE:` footer)
- never add a `Co-Authored-By` trailer (including `Co-Authored-By: Claude`)
- never include `Generated with Claude`, `Created with Claude`, `🤖`, or any other AI attribution
- never amend prior commits unless the user explicitly asks
- never skip hooks (`--no-verify`, `--no-gpg-sign`)
- never push from this command — pushing is `/build-pr`'s job
- never `git add -A`, `git add .`, or `git add <dir>` — explicit paths only
- if a pre-commit hook fails on one group, fix the underlying issue and create a **new** commit for that group

## Human Gate (Required At End)

After all commits land, stop and ask the user:

> N commits landed on branch `<target-branch>`:
>   <sha1>  <subject1>
>   <sha2>  <subject2>
>   <sha3>  <subject3>
> Proceed to `/build-pr`, or stop?

## Output

Return:

- ordered list of commits: SHA, scope, subject, file count
- branch name
- working tree clean check
- **next command to run (after user approval):** `/build-pr <feature-slug>`
