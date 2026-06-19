# Next.js

Status: company-customizable standard

Used in:

- `xuno-webapp`

This standard is for the customer-facing Next.js app in this repo. It should be refined around the team’s preferred app-router practices, but it should keep server and client responsibilities explicit.

## Module or Component Structure

- Use route and feature boundaries as the first organizing principle.
- App-router files should stay thin and compose feature modules, shared layout pieces, and boundary helpers.
- Keep transport concerns, analytics, store logic, and UI composition in separate modules once they become non-trivial.
- Shared UI belongs in reusable component areas only when the abstraction is stable across flows.
- Browser-only vendor integrations should stay in clearly client-side modules.

## State Management Guidance

- Use local component state for local interaction.
- Use the existing shared-store patterns only for cross-route or broadly shared client state.
- Keep server-derived data and client-only UI state conceptually separate even when both appear in one screen.
- Do not mirror API data into multiple client stores unless there is a strong reason.

## Routing Guidance

- Follow app-router conventions consistently.
- Route groups, nested layouts, and page boundaries should reflect product structure, not incidental file convenience.
- Guard logic, redirect behavior, and auth-aware navigation should be centralized at route or middleware boundaries where possible.
- Do not spread route protection logic across many leaf components.
- Client components should be marked intentionally, not by default.

## Validation Patterns

- Validate user input before submission using the app’s chosen validation approach.
- Re-validate transformed payloads before crossing app-specific API boundaries if the transformation can change semantics.
- Environment-dependent values and analytics payloads should be normalized before use.
- Query params, route params, and browser-storage derived values should be treated as untrusted input.

## API Boundary Rules

- Keep API calls in dedicated client or service layers.
- Distinguish clearly between:
  - server-side data work
  - client-side fetches
  - proxy or middleware behavior
  - analytics vendor calls
- Browser-only SDKs must not leak into server-side modules.
- Auth, token refresh, and request decoration should be centralized rather than recreated per feature.
- When backend contracts are awkward, adapt them once in a boundary layer rather than spreading contract quirks through UI code.

## Testing Patterns

- Route-level behavior should be tested where redirects, auth gating, or shared layout behavior matter.
- Feature tests should cover:
  - forms
  - API state transitions
  - important store interactions
  - client-only vendor initialization paths
- Boundary helpers such as auth utilities, route guards, and analytics managers deserve focused tests because they affect many screens.
- Prefer tests that confirm user-visible behavior and data flow over tests that assert on internal component trivia.

## Anti-Patterns to Avoid

- Marking large areas as client components without a clear need
- Duplicating auth and fetch behavior across many route files
- Calling browser SDKs from mixed or server-adjacent modules
- Parsing route params or query params ad hoc in many places
- Route files growing into full feature implementations with no supporting modules
- Treating app-router structure as a place to hide business logic

