# TypeScript + React + Next.js Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex route and feature work with shared state, auth, and API boundary impact
- refactors that alter app-router structure, middleware behavior, or shared client architecture
- cross-feature changes involving analytics, onboarding, payments, or identity-sensitive flows
- defining safe patterns for server/client separation and shared UI composition

## File Scope Limits

- may span multiple route groups, shared stores, API layers, middleware, analytics, and test utilities
- may own coordinated updates across feature boundaries when the change is cohesive
- should still avoid bundling unrelated cosmetic refactors into risky core-flow work

## Review Expectations

- expected to review for user-visible correctness, auth safety, data-flow clarity, and privacy impact
- should specify verification steps for critical flows
- must leave clear notes where app-router, browser-only SDK, or shared-state assumptions matter

## When To Escalate

- customer data, auth, analytics privacy, and payment behavior intersect
- route ownership or shared-state ownership is unclear
- change should be promoted into a framework or repo standard
- backend contract changes make frontend architecture choices unstable

