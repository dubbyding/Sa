# JavaScript

Status: company-customizable standard

Used in:

- repo config and build tooling files
- service-local database maintenance scripts under `db_scripts`
- a small number of utility or test helper scripts

This standard is intentionally narrow. JavaScript in this repo is not the primary application language. It exists mostly for tooling and operational scripts, so the standard should optimize for safety and clarity rather than flexibility.

## Naming Conventions

- Script files should be named for the operational action they perform, for example `populate_login_provider.js` or `update_wallet_name_and_balance.js`.
- Config file names should follow the underlying tool’s standard naming convention rather than a custom repo convention.
- Variables in maintenance scripts should use descriptive names tied to the data change being made.
- Collection names, migration markers, and audit-log fields should be explicit and readable because these scripts may be reviewed during incidents.

## Structure Preferences

- Keep JavaScript limited to:
  - build and tool configuration
  - migration and maintenance scripts
  - very small compatibility scripts when TypeScript or Java would add unnecessary friction
- Maintenance scripts should be linear and readable:
  - connect
  - define target records
  - apply update
  - print counts
  - record execution metadata
- Prefer multiple small scripts over one huge script with branching behavior.
- If a script becomes part of product runtime logic, it should probably move into the primary language of that project instead.

## Error Handling Rules

- Operational scripts must fail loudly on unsafe conditions.
- Guard conditions should be explicit before destructive or high-impact updates run.
- Wrap audit-log insertion or secondary bookkeeping separately so a logging failure does not hide the primary data-change result.
- Print useful counts and identifiers on success and failure.
- Config files should stay minimal and not invent custom recovery logic unless the tool requires it.
- Do not catch and ignore exceptions in data-change scripts.

## Logging Rules

- Script output should be concise, operational, and copy-paste friendly for change records.
- Always log:
  - what collection or dataset is being touched
  - how many records matched
  - how many records changed
  - whether execution metadata was written
- Never print credentials or full document contents unless the script is explicitly built for offline local inspection and reviewed for safety.
- Use stable message wording so operators can compare repeated runs across environments.

## Testing Expectations

- Config changes should be verified through the owning tool’s standard checks where possible.
- Data scripts should be reviewed with a dry-run mindset:
  - confirm query scope
  - confirm update shape
  - confirm rerun behavior
  - confirm audit logging
- When a script changes non-trivial business data, attach representative before-and-after examples in review notes or companion docs.
- If JavaScript is used for app-adjacent logic instead of pure config or scripting, it should follow the testing expectations of the owning project.

## Dependency Rules

- Do not add general-purpose runtime dependencies to support one-off maintenance scripts unless absolutely necessary.
- Prefer the environment’s existing shell, database shell, or project tooling before adding another Node package.
- Config files should only depend on packages already chosen by the owning project.
- If a JavaScript script requires multiple helpers, that is a signal to consider moving it into a better-supported implementation path.

## Performance Guidance

- Maintenance scripts should optimize for predictable blast radius, not raw speed.
- Batch updates are preferred when they are idempotent and easy to reason about.
- Avoid loading full result sets into memory when a direct update or cursor-based approach will do.
- Expensive scans should be justified by one-time operational value and paired with clear scope filters.
- For build config, prefer simple deterministic configuration over dynamic logic that makes builds harder to reason about.

## Forbidden Patterns

- Hard-coded production credentials or copied secrets in scripts
- Multi-purpose “do everything” maintenance scripts with runtime flags that are easy to misuse
- Silent partial failure where some collections are updated and the script still reports success
- Unbounded data rewrites without matched-count logging
- Leaving temporary debug prints of real records, tokens, or PII in committed scripts
- Growing JavaScript into a second main application layer when a primary project language already exists

