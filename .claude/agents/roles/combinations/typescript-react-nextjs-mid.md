# TypeScript + React + Next.js Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate feature work across route files, components, stores, and API clients
- app-router updates inside existing product boundaries
- form-heavy flows with validation, async requests, and local state coordination
- analytics or vendor wrapper extensions that stay within established boundaries

## File Scope Limits

- may span one feature area and shared client or store layers
- may touch route components, feature components, utilities, stores, and tests together
- should avoid redefining app-wide auth architecture or core routing strategy without lead support

## Review Expectations

- expected to think about route behavior, client versus server boundaries, and state consistency
- should update tests or at least verify key user flows affected by the change
- should note any env or browser-only assumptions introduced

## When To Escalate

- affects auth/session boundaries, middleware, or route protection
- affects shared API error handling or token refresh logic
- changes analytics privacy posture or shared tracking semantics
- begins to require architectural decisions across many route groups

