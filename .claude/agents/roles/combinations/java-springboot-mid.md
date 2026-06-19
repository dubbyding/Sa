# Java + Spring Boot Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate feature work inside one Spring service
- extending an existing integration path with matching service, DTO, mapper, and test updates
- adding or updating Kafka producers or consumers within an established pattern
- refining service-layer validation or error handling
- adding integration tests for existing controller or service behavior

## File Scope Limits

- may span one service comfortably and a small adjacent contract surface when necessary
- may touch a coherent set of files across:
  - controller
  - service
  - repository
  - config
  - tests
- should avoid repo-wide standards, shared auth architecture, cross-service rollout logic, and risky migration ownership without lead involvement

## Review Expectations

- should provide a review-ready change with tests and notes on behavior impact
- expected to think about failure paths, replay behavior, and config drift where relevant
- changes in integration-heavy flows should come with explicit mention of idempotency, retries, or ordering assumptions

## When To Escalate

- crosses service boundaries in a way that changes ownership or contract shape
- touches payment or ledger semantics
- touches resource-server rules, token issuance, or permission models
- introduces or modifies migrations, schedulers, or state transitions
- ambiguity exists between local pattern and better architectural direction

