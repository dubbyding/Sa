# Dart + Flutter Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate feature work spanning widgets, bloc or cubit state, models, and service wrappers
- route-flow updates within existing app architecture
- safe extensions to analytics or integration wrappers when patterns already exist
- test updates for meaningful state and UI transitions

## File Scope Limits

- may span one feature and related shared utilities or models
- may touch shared components when reuse is already established
- should avoid redefining startup order, DI patterns, or cross-app navigation architecture without lead involvement

## Review Expectations

- expected to consider state ownership, widget rebuild impact, and integration error handling
- should update bloc, cubit, or widget tests where behavior changes
- should note any env, platform, or SDK assumptions added by the change

## When To Escalate

- touches auth, payments, secure storage, Firebase bootstrap, analytics privacy, or platform integration internals
- requires architecture changes across multiple features
- generated code or API model changes have broader downstream impact

