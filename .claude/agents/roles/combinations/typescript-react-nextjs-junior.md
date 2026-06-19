# TypeScript + React + Next.js Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small UI updates within an existing route or feature
- low-risk form, text, or component changes
- simple client-side validation or analytics wiring following local precedent
- small API client or store usage fixes with clear examples

## File Scope Limits

- stay within one feature or route area
- prefer a small set of related files such as:
  - one page or component
  - one form or store helper
  - nearby tests or docs
- avoid auth helpers, shared request boundaries, middleware, analytics identity logic, or cross-route state architecture

## Review Expectations

- should leave easy-to-follow diffs and explain the user-visible change
- if request or validation logic changes, note the API or store involved
- tests are expected when a reusable component or important form behavior changes

## When To Escalate

- touches auth flow, token handling, route guards, middleware, or shared API client behavior
- changes analytics identity, PII handling, or vendor initialization behavior
- requires a new cross-feature state pattern
- no clear existing pattern matches the requested change

