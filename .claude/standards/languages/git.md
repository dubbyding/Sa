# Git Standards

Commit and branch discipline for this monorepo.

## Commit Message Format

Base format is [Conventional Commits](https://www.conventionalcommits.org/).

### Rule

- If the current branch name starts with a ticket identifier (e.g. `PROJ-123`, `PROJ-123-add-beneficiary`), use:

  ```
  <TICKET> (<type>)(<scope>): <short description>
  ```

  - `<scope>` is **required** when the commit is bounded to one project (service or app) — use the project directory name (e.g. `account-service`, `web-app`, `connector-service`)
  - `<scope>` is `agentic` for repo-wide agentic setup commits (`.claude/`, `.vibe/`, root `AGENTS.md`, `CLAUDE.md`, root config)
  - `<scope>` may be omitted only when the change is genuinely cross-cutting and small (rare)

  Examples:

  - `PROJ-123 (feat)(account-service): add beneficiary detection by country`
  - `PROJ-123 (chore)(agentic): tighten build-commit secret scan`

- Otherwise, use plain Conventional Commits:

  ```
  <type>(<scope>): <short description>
  ```

  Example: `feat(account-service): add beneficiary detection by country`

### Branch → Ticket Detection

A branch is treated as ticketed when its name matches `^[A-Z][A-Z0-9]+-\d+`. Examples:

- `PROJ-123` → ticket is `PROJ-123`
- `PROJ-123-add-beneficiary` → ticket is `PROJ-123`
- `feat/PROJ-123-add-beneficiary` → ticket is `PROJ-123`
- `main`, `feature/cleanup`, `fix-typo` → no ticket; use plain Conventional Commits

When the branch matches the ticket pattern anywhere, extract the first match as the ticket.

## Allowed Types

- `feat` — new user-facing feature
- `fix` — bug fix
- `refactor` — restructure without behavior change
- `perf` — performance change
- `test` — tests only
- `docs` — docs only
- `build` — build system, Gradle, npm, Flutter, Docker
- `ci` — CI config
- `chore` — repo housekeeping
- `style` — formatting only, no logic
- `revert` — reverts a previous commit

## Subject Rules

- subject line max length: **72 characters**
- imperative mood (`add`, `fix`, `remove`, not `added`, `fixes`, `removed`)
- no trailing period
- lowercase after the colon unless the first word is a proper noun
- scope is the affected service or app when relevant: `account-service`, `userdata-api`, `transaction-service`, `notification-service`, `authentication-api`, `couponcode-service`, `connector-service`, `web-app`, `admin-app`, `mobile-app`

## Body — Not Used

Commits are **subject-only**. Do not add a body.

- put everything needed into the subject line (keep it ≤72 chars, imperative)
- if a change is too complex to summarize in one subject line, it is too big — split it into smaller commits
- motivation/context belongs in the PR description, `RECAP.md`, or the ticket — not the commit body

## Footer — Not Used (one exception)

Do not add a footer or any trailer line. The **only** permitted footer is the Conventional Commits breaking-change marker, because it is semantically required:

- `BREAKING CHANGE: <explanation>`

No `Refs:`, no `Reverts:`, no `Co-Authored-By` (human or AI), no other trailers.

## Forbidden

- `🤖 Generated with Claude Code`, `Generated with Claude`, `Created with Claude`, `Made with Claude`
- any `Co-Authored-By` trailer (including `Co-Authored-By: Claude`) — commits are subject-only
- a commit body (other than the lone `BREAKING CHANGE:` footer exception above)
- emoji prefixes on the subject line (gitmoji style)
- WIP or temporary subjects on shared branches (`wip`, `tmp`, `asdf`, `fix stuff`)
- bundling unrelated changes into one commit
- amending shared commits already pushed (use a new commit)

## Examples

All commits are a single subject line (no body, no trailer).

Ticketed branch `PROJ-456-fix-beneficiary-page-index`:

```
PROJ-456 (fix)(transaction-service): clamp page index in /transaction/beneficiary
```

Non-ticket branch `feature/sncl-card-received-fix`:

```
fix(account-service): populate clientId from JWT on /sncl-card/received
```

Plain refactor:

```
refactor(transaction-service): extract MongoConnectionFactory
```

Breaking change (the lone permitted footer):

```
feat(userdata-api)!: expose country at top level of profile response

BREAKING CHANGE: userOnboarding.country moves to a top-level country field
```

## Quick Checklist Before Committing

- branch name checked for ticket prefix
- subject ≤72 chars, imperative, no period
- type is in the allowed list
- scope set to the affected service or app when one dominates
- subject-only: no body, no trailer (no `Co-Authored-By`), no footer except a required `BREAKING CHANGE:`
- no secrets staged
- only files relevant to this change staged
- pre-commit hooks pass; do not use `--no-verify`

