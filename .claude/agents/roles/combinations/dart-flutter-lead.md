# Dart + Flutter Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex feature or platform work across multiple Flutter layers
- startup, auth, payment, secure-storage, or analytics-sensitive changes
- architectural improvements to feature boundaries, state ownership, or integration wrappers
- rollout-sensitive mobile or web app changes with high user impact

## File Scope Limits

- may span multiple features, shared services, DI setup, env wiring, navigation, and test layers
- may own coordinated changes across app and design-system layers when justified
- should still separate risky infrastructure work from unrelated UI cleanup

## Review Expectations

- expected to self-review for correctness, app lifecycle impact, state consistency, and privacy risk
- should specify verification across affected platforms or flavors when relevant
- must leave strong notes for any remaining manual validation needs

## When To Escalate

- change should become a shared Flutter standard rather than a local implementation
- platform behavior, privacy posture, and backend contract changes intersect
- startup or auth architecture is unclear
- safest rollout depends on product or architectural policy decisions

