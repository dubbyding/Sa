# Flutter

Status: company-customizable standard

Used in:

- `mobile-app`
- `mobile-app/packages/design_system`

This standard is for the Flutter applications and shared design-system package in this repo. It should be tuned by the team, but it should preserve clear feature boundaries and keep platform integrations behind stable wrappers.

## Module or Component Structure

- Organize code by feature first, then by state, models, and widgets within that feature.
- Keep shared design-system components in the design-system package or shared UI layers, not copied between features.
- App bootstrap, environment wiring, and service registration should remain in the established startup and DI layers.
- Platform-specific integrations should live behind utility, manager, or service wrappers rather than inside widgets.
- Large screens should compose smaller widgets with clear ownership of layout, state, and side effects.

## State Management Guidance

- Follow the established bloc or cubit patterns already used by the app.
- Feature state should be owned by the feature unless a wider cross-app concern truly exists.
- Do not create multiple competing state-management styles inside one feature.
- Keep long-lived app state, transient UI state, and server-derived state conceptually separate.
- State transitions for auth, onboarding, payments, or analytics identity should be modeled explicitly rather than hidden in widget callbacks.

## Routing Guidance

- Navigation structure should reflect feature ownership and user journey, not only widget hierarchy.
- Centralize route definitions and navigation helpers where that improves consistency.
- Auth and onboarding gates should be handled at clear navigation boundaries.
- Avoid embedding deep navigation decision trees inside leaf widgets when a higher-level flow object or coordinator is the real owner.

## Validation Patterns

- Validate user input before API submission and again where transformed data crosses a boundary into network, storage, or SDK calls.
- Model validation rules close to the owning feature, with shared validators extracted only when genuinely reused.
- Environment-derived configuration, platform callbacks, and deep-link or route payloads should be treated as untrusted input.
- Device and SDK integration data should be normalized before it reaches feature state.

## API Boundary Rules

- Network access should go through the app’s client and service layers instead of ad hoc calls from widgets.
- Vendor SDKs such as analytics, auth, and payment SDKs should be wrapped behind local abstractions.
- Widgets should consume domain-friendly models rather than raw transport payloads whenever possible.
- Secure storage, local persistence, and remote APIs are all boundaries and should have clear owners.
- Feature code should not know more than necessary about environment wiring, headers, or vendor-specific setup.

## Testing Patterns

- Add bloc or cubit tests for meaningful state transitions.
- Add widget tests for critical user flows and UI branching.
- Add focused tests for service wrappers when they transform or filter integration payloads.
- Shared design-system components should be tested when behavior or theming logic is important.
- Startup, auth, and payment-sensitive flows should have smoke or integration-style coverage when initialization order matters.

## Anti-Patterns to Avoid

- Business logic inside large widget trees or `build` methods
- Direct SDK usage spread through feature widgets
- Multiple state layers representing the same source of truth
- Navigation decisions buried in low-level components
- Hand-editing generated model code
- Shared component extraction that erases domain-specific clarity

