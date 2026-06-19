# TypeScript + NestJS Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small DTO, schema, or controller updates following existing module patterns
- test updates in one NestJS module
- simple config wiring or route additions with close local precedent
- low-risk repository or mapper fixes

## File Scope Limits

- stay inside one NestJS module when possible
- avoid touching queue processors, Kafka internals, shared config services, or provider adapters unless the change is extremely small and well-scoped
- do not own multi-module payment or refund workflows

## Review Expectations

- should produce small, easy-to-review diffs
- must call out affected module and route or service method
- tests should be updated when behavior changes, especially for DTO validation or controller responses

## When To Escalate

- touches BullMQ, Kafka, retry behavior, provider status mapping, or persistence semantics
- touches payment, refund, OAuth, or external-provider auth logic
- requires changes in more than one domain module
- no clear module-local example exists

