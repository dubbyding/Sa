# Java + Spring Boot Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small controller or DTO updates that follow an existing local pattern
- low-risk service-method changes inside one bounded feature
- request or response field additions with matching mapper updates
- straightforward config or doc updates
- simple test additions that mirror nearby examples

## File Scope Limits

- stay within one service
- prefer one feature area at a time
- avoid touching more than a small set of related files such as:
  - one controller
  - one service
  - one mapper or DTO pair
  - nearby tests
- do not own migrations, FSM packages, shared auth config, or multi-service contract changes

## Review Expectations

- must be reviewed by a stronger role if the change affects behavior rather than presentation or plumbing
- should leave behind enough context for review:
  - what changed
  - which endpoint or flow is affected
  - which tests were updated
- happy-path only changes are acceptable only for clearly low-risk code

## When To Escalate

- touches auth, permissions, OAuth, JWT, internal client credentials, or security config
- touches payouts, refunds, balances, webhook handlers, Kafka listeners, jobs, or state machines
- requires a migration or data backfill
- requires changing more than one service
- no close local example exists to copy safely

