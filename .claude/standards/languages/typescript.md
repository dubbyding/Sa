# TypeScript

Status: company-customizable standard

Used in:

- `connector-service`
- `admin-app`
- `web-app`

This standard covers both NestJS backend code and React-based frontend code in this repo. Teams should refine it to fit shared expectations without erasing the different needs of service and app code.

## Naming Conventions

- File names should follow the local project style that already exists:
  - kebab-case for NestJS service, DTO, schema, and module files
  - PascalCase or feature-based file names where the frontend already does so for React components
- Class names should use PascalCase and include the domain role, such as `MuthootPaymentService`, `AnalyticsManager`, `LockedAccountsTable`.
- Interfaces and types should have meaningful domain names. Prefixing with `I` is acceptable only where it is already established in that project, such as `IUserProfile`.
- DTO, schema, repository, and controller names should be explicit about the integration or domain they represent.
- Hooks, helpers, and utilities should describe business intent, not just technical mechanism. Prefer `useExchangeRateHandler` over `useData`.
- Avoid abbreviations that are not already normal in the repo’s business language.

## Structure Preferences

- Keep code grouped by feature or domain, not by low-level primitive type alone.
- In NestJS:
  - modules define boundaries
  - services own workflow logic
  - controllers expose transport edges
  - DTOs validate and shape contracts
  - repositories isolate persistence
  - queue and Kafka integration code lives in clear integration-focused folders
- In React apps:
  - pages or routes compose features
  - shared UI belongs in reusable component areas
  - API client code, store code, analytics code, and validation logic should not be mixed into view files unless the behavior is truly tiny
- Keep vendor-specific logic separated from product logic. For example, analytics vendors and payment partners should stay behind shared managers or service wrappers.
- Prefer additive change in event payloads and API adapters rather than broad rewrites of existing shapes.

## Error Handling Rules

- Do not throw raw strings.
- Convert external-service failures into typed or clearly classified errors before they escape a module boundary.
- NestJS services should distinguish between:
  - validation failures
  - transport failures
  - partner business failures
  - unexpected internal failures
- Frontend code should degrade gracefully for optional integrations like analytics. A vendor failing to initialize should not take down the app shell.
- Async operations must have explicit failure handling. Unawaited promises are only acceptable when the fire-and-forget behavior is intentional and documented by the call site.
- When wrapping errors, preserve the useful root message or cause so debugging stays possible.
- Never expose secrets, full provider payloads, or sensitive user attributes in thrown client-visible errors.

## Logging Rules

- Backend TypeScript code should use the project logging layer already in place rather than ad hoc `console.log`.
- Frontend logging should route through the local logger abstraction when one exists, and should stay sparse in user-facing bundles.
- Log integration lifecycle events with identifiers that help operations trace a flow:
  - transaction id
  - partner transaction number
  - queue job id
  - webhook reference
- Avoid logging large SOAP, REST, or analytics payloads unless redaction is explicit and the verbosity level is appropriate.
- Debug logs are fine for queue scheduling, retry decisions, and provider response interpretation.
- Error logs should explain whether work failed permanently, is being retried, or was safely ignored.

## Testing Expectations

- For NestJS modules, test:
  - DTO validation
  - service success and failure paths
  - repository interactions where state changes matter
  - queue and retry behavior for long-running provider workflows
- For React apps, test:
  - critical state transitions
  - form validation and submission behavior
  - analytics or provider wrappers when they transform important data
  - auth and guarded navigation behavior where relevant
- Integration-heavy changes should include replay or duplicate-delivery coverage when queues, webhooks, or idempotent APIs are involved.
- Keep tests close enough to the domain to explain intent. Over-mocking that hides the business behavior is discouraged.
- If a change touches payments, auth, webhooks, or event handling, a simple snapshot or render test is not enough.

## Dependency Rules

- Prefer the frameworks and libraries already standard in each project:
  - NestJS patterns in `connector-service`
  - React plus existing state and validation choices in the frontend apps
- New dependencies need a clear reason that the current stack cannot satisfy cleanly.
- Avoid adding overlapping libraries for:
  - HTTP clients
  - form management
  - validation
  - state management
  - date handling
  unless the project has explicitly decided to migrate.
- Browser-only vendor SDKs should stay in isolated client-only modules.
- Backend provider SDKs should sit behind interfaces or service wrappers so the domain layer is not tied directly to SDK details.

## Performance Guidance

- Keep serialization and transformation work close to boundaries, not repeated across multiple layers.
- Lazy-load optional vendor SDKs in frontend apps when that pattern already exists, especially for analytics and behavior-capture tools.
- Avoid unnecessary rerenders caused by oversized global state or broad selectors.
- For backend queues and partner adapters, be explicit about concurrency, retry limits, and dedupe assumptions.
- Prefer incremental payload changes over replacing large objects in stores when only a small part changes.
- Avoid repeated parsing, repeated environment reads, or repeated config construction in hot code paths.

## Forbidden Patterns

- `any` as the default escape hatch for domain code
- Business logic buried in controllers, React pages, or queue processor glue code
- Direct SDK calls spread across feature code when a shared adapter already exists or is warranted
- Silent promise rejection or intentionally ignored async failures without comment and logs
- Client-visible error strings that expose internal endpoints, tokens, or provider secrets
- Broad utility folders becoming the default home for new business logic
- Copy-paste DTOs or response mappers for multiple providers without extracting a deliberate shared contract

