# TypeScript + NestJS Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex provider workflow work across modules
- payment, refund, queue, Kafka, or OAuth-heavy changes
- architectural cleanup of module seams and shared config or transport boundaries
- rollout planning for risky integration behavior changes

## File Scope Limits

- may span multiple NestJS modules and shared infra areas
- may own coordinated updates across controllers, services, schemas, repositories, queues, Kafka, and tests
- should intentionally separate strategic refactors from urgent risk fixes when possible

## Review Expectations

- expected to verify transport boundaries, persistence behavior, retry semantics, and operational failure modes
- should document assumptions about ordering, dedupe, and recovery
- must leave strong tests or explicit validation notes for remaining risks

## When To Escalate

- ownership between Xonnector and a Spring service is unclear
- provider behavior requires new architecture or shared standards
- change modifies system-level retry or queue policy
- security, financial, and operational concerns overlap in one flow

