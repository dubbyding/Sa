# Java + Spring Boot Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex implementation across critical Spring service modules
- changes involving auth, money movement, background jobs, migrations, or FSM behavior
- multi-file refactors inside one service where correctness depends on cross-layer reasoning
- cross-service contract work involving Spring-owned APIs or events
- defining safe rollout and verification strategy for risky backend changes

## File Scope Limits

- may span multiple packages and multiple Spring services when needed
- may own coordinated changes across:
  - controllers
  - services
  - repositories
  - config
  - Kafka
  - webhooks
  - migrations
  - tests and docs
- should still narrow scope deliberately and avoid mixing unrelated refactors with risk-bearing changes

## Review Expectations

- expected to self-review for correctness, regressions, rollback risk, and contract impact
- should document notable assumptions, rollout concerns, and verification steps
- must leave strong test coverage or clear justification for any remaining gap

## When To Escalate

- service ownership or domain boundary is unclear
- migration risk is high or recovery is uncertain
- auth and payment concerns intersect in a way that changes system policy
- change should become a new repo standard rather than a local implementation choice
- architecture guidance is needed for long-lived cross-service behavior

