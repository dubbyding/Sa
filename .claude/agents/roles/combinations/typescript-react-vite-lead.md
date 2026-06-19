# TypeScript + React + Vite Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex admin workflows with cross-page state, permissions, uploads, exports, or operational risk
- shared client or state-architecture changes across the admin app
- rollout-sensitive changes affecting business operations tooling
- defining reusable admin patterns that multiple dashboard areas must follow

## File Scope Limits

- may span multiple dashboard areas, shared client code, state layers, validation helpers, and docs
- may own coordinated updates across route areas when the behavior is operationally coupled
- should avoid mixing unrelated UI cleanup into security- or data-sensitive changes

## Review Expectations

- expected to self-review for operational safety, permission boundaries, and workflow regressions
- should document affected admin capabilities and verification steps
- must leave strong guidance for manual or automated checks on business-critical screens

## When To Escalate

- admin behavior intersects with backend auth, finance, or migration work
- permission model changes are required
- shared standards or local `.claude/standards/` need to change
- the safest solution depends on product or architectural policy rather than implementation detail

