# TypeScript + NestJS Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate module work involving controllers, services, DTOs, schemas, and repositories
- queue or processor changes within an existing retry model
- provider integration extensions that stay inside one owned flow
- adding or updating unit and e2e coverage for module behavior

## File Scope Limits

- may span one module and adjacent shared infrastructure such as config or queue helpers
- may touch multiple files inside a coherent provider flow
- should avoid redefining system-wide queue semantics, shared auth rules, or cross-module architecture without lead involvement

## Review Expectations

- should include failure-path thinking, especially for retries, duplicates, and partial provider responses
- expected to update tests around DTO validation, service transformation, and queue or processor behavior where applicable
- should leave concise notes about side effects and follow-up jobs

## When To Escalate

- workflow crosses multiple modules or service boundaries
- duplicate processing or idempotency concerns are non-trivial
- contract changes affect external providers or internal clients
- behavior change could alter financial side effects or security posture

