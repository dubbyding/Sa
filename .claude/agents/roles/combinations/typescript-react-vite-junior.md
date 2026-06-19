# TypeScript + React + Vite Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small admin UI changes in an existing page or component set
- low-risk form, table, or validation fixes with nearby examples
- simple Redux usage updates that follow an established slice pattern
- straightforward doc or config edits

## File Scope Limits

- stay within one page area or one shared component area
- may touch a small number of related files:
  - one page or dialog
  - one validation helper
  - one slice or hook
  - nearby tests if present
- avoid permission-sensitive flows, CSV import behavior, shared API clients, and build-mode behavior changes

## Review Expectations

- should explain the admin-visible effect
- should update validation or UI tests when behavior changes materially
- should be easy to verify manually in one flow

## When To Escalate

- touches admin permissions, auth/session handling, uploads, exports, or shared request logic
- requires coordinated changes across many dashboard areas
- changes build-mode or env behavior
- no close local precedent exists

