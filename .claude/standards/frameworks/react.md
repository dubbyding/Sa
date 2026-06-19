# React

Status: company-customizable standard

Used in:

- `xuno-admin`
- `xuno-webapp`

This standard covers React usage across the frontend apps in this repo. It should be customized per app where necessary, but the team should try to preserve consistent component and state patterns across both codebases.

## Module or Component Structure

- Organize by feature or route area first, then by reusable component layer.
- Keep presentational UI, form logic, API calls, analytics hooks, and state orchestration in separate files once a component becomes non-trivial.
- Shared components should be extracted only when they are stable and truly reused.
- Page-level or route-level components should compose feature modules rather than owning all business logic inline.
- Validation, transformation, and vendor adapter code should not live directly inside large JSX files unless the behavior is tiny and local.

## State Management Guidance

- Prefer the state tool already established by the owning app:
  - existing stores in `xuno-webapp`
  - Redux Toolkit in `xuno-admin`
- Keep state close to its owner. Local component state is preferred for purely local UI concerns.
- Promote state to shared stores only when it is cross-route, cross-feature, or needed for coordinated async flows.
- Avoid duplicated sources of truth between store state, server state, and derived UI state.
- Derived values should usually be computed from existing state rather than stored redundantly unless performance or consistency requires it.

## Routing Guidance

- Route ownership should match feature ownership.
- Route components should handle composition, guards, and high-level loading states, then hand off to domain components.
- Avoid burying navigation rules inside random child components when the route or feature boundary is the real owner.
- Shared navigation helpers are acceptable when route rules are repeated and stable.
- Admin and customer experiences should keep clearly separate route mental models, even if they share some UI primitives.

## Validation Patterns

- Form validation should be explicit and centralized in the established validation layer for the app.
- Validate again at the API boundary for transformed payloads when business rules can drift from the raw form rules.
- Keep validation messages and field mapping close enough to the form to stay maintainable, but move reusable validation logic into shared modules when repeated.
- Vendor SDK inputs, analytics events, and client-side persistence payloads should be validated or normalized before use.

## API Boundary Rules

- API clients should be the boundary for HTTP transport details.
- Components should consume typed request and response helpers rather than building raw fetch or axios payloads inline across the app.
- Keep serialization, auth-header handling, retry behavior, and error mapping inside shared client layers when possible.
- UI components should not depend directly on backend DTO quirks if a local adapter can isolate that shape.
- Analytics and other browser vendors are also API boundaries and should be accessed through shared managers, not scattered direct SDK calls.

## Testing Patterns

- Test route or feature behavior, not only small rendering snapshots.
- Add tests for:
  - validation behavior
  - important async states
  - guard or redirect logic
  - state updates after successful and failed API calls
- Shared state selectors and transformation helpers should have focused tests when they encode business logic.
- Analytics or vendor wrappers should be tested where they transform or filter meaningful data.
- Prefer tests that explain user behavior and domain consequences over tests that merely mirror implementation details.

## Anti-Patterns to Avoid

- Huge route components that combine fetch logic, validation, analytics, and rendering in one file
- Multiple competing state layers for the same data without a clear source of truth
- Direct API calls repeated across components instead of shared boundary code
- Form validation duplicated inconsistently across similar screens
- Business logic hidden inside JSX branches or inline callbacks
- Premature extraction of generic components that erase domain clarity

