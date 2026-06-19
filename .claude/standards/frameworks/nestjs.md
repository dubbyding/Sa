# NestJS

Status: company-customizable standard

Used in:

- `Xonnector`

This standard is for the NestJS integration service in this repo. It should be refined with team-specific conventions while keeping the current module-oriented architecture clear and safe for external-provider work.

## Module or Component Structure

- Organize code by domain module, not by generic file type across the whole project.
- A typical module should keep together:
  - controller
  - service
  - DTOs
  - schemas
  - repository or persistence abstraction
  - ports or provider interfaces where useful
- Shared infrastructure such as config, Kafka, auth helpers, and queue setup can live in dedicated cross-cutting modules.
- Provider-specific logic should stay inside the owning domain module unless it becomes a true platform concern.
- Queue processors should stay close to the domain they mutate.

## State Management Guidance

- Persisted integration state should be the source of truth for long-running provider workflows.
- Queue retry state, partner transaction state, and reconciliation state should be explicit in repositories and status helpers rather than inferred from logs.
- If a service method schedules follow-up work, the persistence update and queue intent should be easy to trace together.
- Keep status mapping in one well-owned place per provider whenever possible.

## Routing Guidance

- Controllers should expose only the API surface owned by the module.
- Admin, internal, and provider-facing routes should be separated clearly when their consumers differ.
- Webhook or callback endpoints should be isolated from normal client-facing transaction routes.
- Routes should reflect domain ownership, not temporary implementation convenience.

## Validation Patterns

- Use DTO classes and validation decorators for controller input.
- Validate queue payloads and Kafka messages at the module boundary, even if they come from internal producers.
- Keep provider response normalization and validation explicit before persistence updates.
- When provider inputs are partial or inconsistent, validate before mutating local state.
- Do not rely on external partner correctness as a replacement for local validation.

## API Boundary Rules

- Controllers and message handlers are adapters. Services own the behavior.
- Repositories and schema layers should not expose transport-specific shapes if a domain DTO is more stable.
- SOAP, REST, Kafka, and queue integration code should be wrapped behind service or port layers so domain logic is not tightly coupled to a transport implementation.
- Config values should be accessed through the local config layer rather than scattered environment reads.
- External-provider and internal-client contracts should remain distinct unless the overlap is intentional and documented.

## Testing Patterns

- Add unit tests for:
  - DTO validation
  - provider response transformation
  - repository update behavior
  - service retry and scheduling decisions
- Add processor tests for delayed jobs, retries, and duplicate work handling.
- Add controller tests for critical route behavior and error mapping.
- E2E coverage is expected when module wiring, auth, or queue integration meaningfully affects correctness.
- Payment and refund flows need failure-path coverage, not just success-path assertions.

## Anti-Patterns to Avoid

- Controller methods that directly perform provider transport work
- Queue processors that embed large amounts of business logic with no service abstraction
- Reusing raw provider DTOs as local domain models
- Direct environment access throughout the codebase instead of a config service
- Module boundaries that become meaningless because shared folders absorb all new behavior
- Unbounded retries or duplicate queue scheduling without explicit safeguards

