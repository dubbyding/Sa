# Java

Status: company-customizable standard

Used in:

- `account-service`
- `authentication-api`
- `couponcode-service`
- `notification-service`
- `transaction-service`
- `userdata-api`

This standard is for the Spring Boot services in this repo. It is intentionally opinionated toward the existing the project service layout and should be adapted as team conventions evolve.

## Naming Conventions

- Package names should stay under the service root package already in use, typically `com.example.api.*`.
- Class names should reflect role and domain together, for example `PlaidController`, `RefreshTokenServiceImpl`, `TransactionEventListener`.
- Use suffixes consistently for framework-facing types:
  - `Controller`
  - `Service` or `ServiceImpl`
  - `Repository`
  - `Mapper`
  - `Dto`
  - `Request` and `Response`
  - `Config`
  - `Listener`
- Enum names should be business-readable and stable. Do not hide provider or workflow meaning behind abbreviations unless the domain already uses them everywhere.
- Method names should describe the domain action, not the transport detail. Prefer `createLinkToken`, `syncKycStatus`, `updateWithResponse` over generic verbs like `process` or `handleThing`.
- Constants should be uppercase snake case and grouped by domain or concern instead of one large constants dump.

## Structure Preferences

- Keep the current layered service shape unless there is a strong reason to deviate:
  - controllers at the edge
  - services for business behavior
  - repositories for persistence
  - mappers for translation
  - config for runtime wiring
  - `kafka/`, `webhooks/`, `migrations/`, and `restclients/` for cross-cutting integration areas
- Organize by domain first, then technical role. A payment feature split across `payout/`, `transaction/`, `webhooks/`, and `restclients/` is acceptable when those boundaries are real, but avoid dumping unrelated classes into generic shared folders.
- Controllers should stay thin:
  - validate input
  - check authorization or context mismatches
  - delegate to services
  - shape the response
- Services should own workflow rules, state transitions, and partner status mapping.
- Provider-specific clients and DTOs should stay isolated under the relevant integration package. Do not collapse different partner contracts into one “generic” client layer unless the behavior is truly shared.
- Database migrations belong in the established migration locations and should not be mixed into runtime service classes.

## Error Handling Rules

- Convert user-facing validation failures into explicit bad-request style responses instead of allowing broad exception fallthrough.
- Throw domain-meaningful exceptions from service layers when behavior cannot continue safely. Do not throw plain `RuntimeException` without context.
- Separate transient external failures from business-rule failures. Retries and alerts depend on that distinction.
- Preserve the current pattern where some integration handlers intentionally treat “not found” as benign when duplicate webhook or callback delivery is expected. Document that choice in code comments or tests.
- Never swallow exceptions in side-effecting financial, auth, or migration paths. If a fallback is intentional, log it and make the fallback obvious.
- Exception messages must be actionable for operators but must not leak secrets, tokens, or raw PII.

## Logging Rules

- Use structured `slf4j` logging with parameterized messages.
- Log at the boundary of important actions:
  - inbound request intent
  - outbound partner call start and result
  - state-transition outcome
  - retry or fallback decisions
- Include stable correlation fields when available, such as account id, transaction id, payment instrument id, webhook id, or partner transaction number.
- Do not log raw access tokens, refresh tokens, secrets, full webhook payloads, bank credentials, or highly sensitive identity documents.
- `info` should capture business-significant flow milestones.
- `debug` should capture verbose transport or mapping details that are useful during investigation.
- `error` should be reserved for failed work, not expected validation outcomes.
- If a failure is retriable or intentionally ignored, say that explicitly in the log message.

## Testing Expectations

- Every non-trivial controller path should have at least request-validation and auth-context coverage.
- Service tests should cover:
  - success path
  - domain rejection path
  - integration failure path
  - duplicate or replay scenarios where relevant
- For risky integrations, tests should include provider status mapping and out-of-order event handling.
- Add integration tests when behavior depends on Spring wiring, security configuration, Kafka serialization, or profile-specific config.
- Migrations should be tested with representative before-and-after data shape assumptions where the migration logic is non-trivial.
- A change that touches auth, payments, background jobs, or webhooks is not complete with only happy-path coverage.

## Dependency Rules

- Prefer existing shared internal libraries already in use by the services before adding a new external dependency.
- New dependencies must have a narrow purpose and a clear owning use case. Avoid libraries that introduce hidden frameworks or duplicate an existing capability.
- Keep provider SDK usage behind service-local abstractions unless the SDK is already a repo-wide standard.
- Do not add dependencies that force broad refactors across all Spring services unless the team has agreed on a platform-level change.
- Annotation-based libraries are acceptable only when they reduce noise without obscuring business behavior.
- Avoid utility libraries that become a second internal platform with unclear ownership.

## Performance Guidance

- Assume backend endpoints may sit on critical money-movement or auth paths. Optimize correctness first, then remove obvious avoidable work.
- Keep controllers and listeners non-blocking in behavior even if the implementation is synchronous. Offload long-running partner follow-up work to existing async patterns where appropriate.
- Avoid repeated remote lookups or serialization work inside loops.
- Be deliberate about Mongo query shape, index usage, and batch updates in migration scripts and background jobs.
- Cache only when staleness rules are clear. Auth key material and partner metadata can be cached, but expiry and refresh behavior must be explicit.
- Avoid large object logging or full payload cloning in hot paths.

## Forbidden Patterns

- Fat controllers that embed business logic, partner calls, or persistence updates
- Catch-all exception handlers that hide the original failure cause
- Logging secrets, tokens, biometrics, or full KYC payloads
- Reusing one provider DTO or status enum across unrelated partner integrations
- Silent retries in financial or auth flows without logs, limits, or idempotency guards
- Generic helper classes with unclear ownership such as `CommonUtils` growth for new domain logic
- Migration logic hidden inside runtime request handlers

## Backend KT Standard — Java Rules

Authority: standard-tier. Enforced at code review (Check 3 "Language standards"). See also `frameworks/spring-boot.md` for the Spring-specific companion rules (services interface+impl, ResultBuilder envelope, `@RequiredArgsConstructor` DI, Swagger/OpenAPI, `@Validated @ConfigurationProperties` config holders, filter-in-derived-query, and injected shared HTTP-client beans).

### 1. No empty lines inside a function

Function bodies read top-to-bottom as a single unit of work. An empty line inside a function signals "two unrelated things are happening here" — split the function instead of adding whitespace.

- Zero blank lines between the opening `{` and the closing `}` of a method body.
- The urge to insert a blank line for readability is a signal to extract a helper method.
- Blank lines between methods are still required (one line).
- Same rule inside lambdas / anonymous inner blocks.
- Applies to all method kinds: instance, static, default-interface, lambdas, constructors.
- No exception. If the body is long enough to "need" a blank line, the body is too long.

Wrong:

```java
public OrderResponse placeOrder(OrderRequest req) {
    User user = userRepository.findById(req.userId())
        .orElseThrow(() -> new NotFoundException("user"));

    Order order = new Order();
    order.setUser(user);
    order.setAmount(req.amount());

    Order saved = orderRepository.save(order);
    notificationService.notifyOrderPlaced(saved);
    return OrderMapper.toResponse(saved);
}
```

Right — extract helpers when the urge to blank-line is strong:

```java
public OrderResponse placeOrder(OrderRequest req) {
    User user = loadUser(req.userId());
    Order saved = persistOrder(user, req);
    notificationService.notifyOrderPlaced(saved);
    return OrderMapper.toResponse(saved);
}

private User loadUser(UUID userId) {
    return userRepository.findById(userId)
        .orElseThrow(() -> new NotFoundException("user"));
}

private Order persistOrder(User user, OrderRequest req) {
    Order order = new Order();
    order.setUser(user);
    order.setAmount(req.amount());
    return orderRepository.save(order);
}
```

Spotless / google-java-format does not enforce this — reviewers do.

### 2. Import order

A consistent import block makes diffs cleaner and merge conflicts rarer.

- Static imports first.
- One blank line.
- Non-static imports.
- No wildcard (`*`) imports — anywhere, ever. Static or non-static.
- Each section alphabetically ordered (case-sensitive, standard ASCII — same as IntelliJ default).
- Applies to production and test sources alike.

Wrong — wildcard, missing blank line, out of order:

```java
import java.util.*;
import java.time.Instant;
import com.example.order.OrderRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
```

Right:

```java
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.example.order.OrderRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
```

IntelliJ → Settings → Editor → Code Style → Java → Imports → set `Class count to use import with *` and `Names count to use static import with *` both to 999 so the IDE never collapses to `*`.

### 3. Parameter order: most specific first

A consistent parameter order makes overloads readable and prevents "which arg goes where" mistakes at call sites.

Order parameters from most identifying to least identifying:

1. Primary identifier — `id` (UUID / Long PK).
2. Secondary identifier — `email`, `username`, `phone`, external ref.
3. Domain values — names, amounts, statuses, dates.
4. Flags / options — booleans and enum modifiers.
5. Cross-cutting context — `Pageable`, `Locale`, `Authentication` last.

If two parameters tie on specificity, the one that uniquely points at a row in the database wins.

Wrong — flag before id, email before id, context mixed in:

```java
User updateProfile(boolean notify, String email, UUID id, String displayName);
List<Order> findOrders(Pageable pageable, OrderStatus status, UUID userId);
```

Right:

```java
User updateProfile(UUID id, String email, String displayName, boolean notify);
List<Order> findOrders(UUID userId, OrderStatus status, Pageable pageable);
```

Repository-style lookup — id beats email beats name:

```java
Optional<User> findUser(UUID id);
Optional<User> findUser(String email);
List<User> searchUsers(String email, String displayName, Pageable pageable);
```

- Applies to interface methods, impl methods, private helpers, static utilities, constructors.
- Records / DTOs follow the same order in their canonical constructor.
- When a method takes both an entity and its parent entity's id (`updateOrderItem(UUID orderId, UUID itemId, ...)`), order from outer to inner — same as URL path order.
- A `Params` object with fields in the wrong order has the same readability problem at construction sites.

### 4. Yoda notation in comparisons

Place the constant on the left of equality / inequality comparisons. A typo becomes a compile error instead of a silent assignment, and removes a class of NPE-on-`.equals` bugs.

- For literals, constants, and known-non-null references, write them on the left of `==`, `!=`, and `.equals(...)`.
- For `String`/object equality, use `"X".equals(value)` — never `value.equals("X")` (NPE when `value` is null).
- Applies in `if`, ternary, loop conditions, switch guards, `Stream.filter`, `assert*` calls.
- Numeric: `0 == count`, `MAX_RETRIES == attempts`, `null == ref`.

Wrong:

```java
if (count == 0) { ... }
if (status == OrderStatus.PENDING) { ... }
if (email.equals("admin@workspace.com")) { ... }   // NPE if email is null
if (user != null && user.getRole().equals("ADMIN")) { ... }
```

Right:

```java
if (0 == count) { ... }
if (OrderStatus.PENDING == status) { ... }
if ("admin@workspace.com".equals(email)) { ... }
if (null != user && "ADMIN".equals(user.getRole())) { ... }
```

Why a typo becomes a compile error:

```java
// Wrong-side: this compiles, silently assigns, always true
if (success = true) { ... }

// Yoda: this fails to compile — `true` is not assignable
if (true == success) { ... }
```

- Does not apply when both sides are variables (`a == b`).
- Does not apply to ordered comparisons (`<`, `<=`, `>`, `>=`) — keep `count < MAX_RETRIES` as-is.
- `Objects.equals(a, b)` is acceptable when either side may be null and you don't need short-circuit semantics — still apply Yoda for the constant case where it adds compile-time safety.

### 5. Null checks: `isNull(x)` / `nonNull(x)`, not `x == null`

Use `java.util.Objects.isNull` and `java.util.Objects.nonNull` (static-imported) for null checks. This is the established repo pattern — search the codebase and you will find it in `AdminKycServiceImpl`, `SilaTokenServiceImpl`, `KycFileAttachmentHandlerService`, `OccupationServiceImpl`, the migrations, and dozens of other services. Mixing `==`-style null checks with `isNull`-style checks fragments the reading surface for no benefit.

- Import statically: `import static java.util.Objects.isNull;` and `import static java.util.Objects.nonNull;`
- Use `isNull(user)` instead of `user == null`.
- Use `nonNull(user)` instead of `user != null`.
- Applies in `if`, ternary, `Stream.filter`, `assert*`, guard clauses.
- Combine naturally with §4 Yoda — `isNull(x)` already removes the wrong-side-assignment risk that Yoda guards against, so prefer `isNull` over `null == x`.
- Exception: `Optional` is preferred over null-checking when the API already returns one — `repo.findById(id).orElseThrow(...)` beats `User u = repo.findById(id).orElse(null); if (isNull(u)) { ... }`.
- For deep navigation chains, do not write `nonNull(a) && nonNull(a.getB()) && nonNull(a.getB().getC())` — refactor to `Optional.ofNullable(a).map(A::getB).map(B::getC)` or extract a helper.

Wrong:

```java
if (user == null) {
    return ResultBuilder.notFound(new DataError("user", "not found"));
}
if (token != null && token.isExpired()) {
    refresh();
}
return account != null ? account.getId() : null;
```

Right:

```java
import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

if (isNull(user)) {
    return ResultBuilder.notFound(new DataError("user", "not found"));
}
if (nonNull(token) && token.isExpired()) {
    refresh();
}
return nonNull(account) ? account.getId() : null;
```

Right — composite guard (matches the `SilaTokenServiceImpl` style):

```java
if (isNull(accessToken) || isNull(expiry) || expiry.isBefore(Instant.now())) {
    refreshToken();
}
```

Right — prefer `Optional` over manual `isNull` when the API gives you one:

```java
// good
return userRepository.findById(userId)
    .orElseThrow(() -> new NotFoundException("user"));

// avoid — works, but adds a null hop the Optional already removed
User user = userRepository.findById(userId).orElse(null);
if (isNull(user)) {
    throw new NotFoundException("user");
}
```

### 6. Max 100 characters per line

Long lines force horizontal scrolling, break side-by-side diffs, and hide trailing logic.

- Hard limit: 100 characters per line, including indentation, for `.java`, `.kt`, `.sql`, `.yml`, `.properties`, and Markdown code fences in this repo.
- Imports and package declarations are exempt — they are auto-generated and breaking them obscures `grep`.
- Wrap method chains, long argument lists, string concatenation, SQL strings.
- Prefer extracting a local variable over wrapping a deeply nested expression.
- IntelliJ → Editor → Code Style → General → Hard wrap at 120 with Visual guides 120 so the right margin is visible while typing. Spotless / google-java-format wraps at 100 by default; stay under 100 when writing manually, the 120 ceiling is a hard backstop.
- Markdown tables with unavoidable long URLs / code samples are the only practical exception — keep prose lines ≤ 120.

Wrong:

```java
return orderRepository.findByUserIdAndStatusAndCreatedAtBetween(userId, OrderStatus.PENDING, start, end, pageable).map(OrderMapper::toResponse);
```

Right — wrap at logical boundaries:

```java
return orderRepository
    .findByUserIdAndStatusAndCreatedAtBetween(userId, OrderStatus.PENDING, start, end, pageable)
    .map(OrderMapper::toResponse);
```

Right — extract when the wrap still feels dense:

```java
Page<Order> orders = orderRepository.findByUserIdAndStatusAndCreatedAtBetween(
    userId, OrderStatus.PENDING, start, end, pageable);
return orders.map(OrderMapper::toResponse);
```

Wrong — long log line:

```java
log.info("placed order id={} userId={} amount={} currency={} status={} createdAt={}", id, userId, amount, currency, status, createdAt);
```

Right — break the format string at a space, never mid-token:

```java
log.info(
    "placed order id={} userId={} amount={} currency={} status={} createdAt={}",
    id, userId, amount, currency, status, createdAt);
```

### 7. Wrapped method signatures: closing `)` on its own line

When a method declaration or method call has parameters wrapped across multiple lines, the closing `)` and the trailing `{` sit on a new line — not on the line of the last parameter.

- Single-line signature → leave it alone.
- Wrapped signature → each parameter on its own line, closing `) {` (or `)` for a call) on its own line at the original indent.
- Same rule for constructors, lambdas with explicit `()`-grouped params, method invocations.
- The closing `)` aligns with the start of the declaration line (column 0 of the method's indent), not with the open paren.
- Do not wrap a 60-char declaration just to apply this layout — single-line stays single-line.
- If Spotless rewrites it on save, raise a follow-up to retune the formatter config — do not fight the formatter line by line.

Wrong — closing paren glued to last param:

```java
public ResponseEntity<Result<OrderResponse>> place(
        @AuthenticationPrincipal UUID userId,
        @Valid @RequestBody OrderRequest req) {
    return orderService.placeOrder(userId, req).toResponseEntity();
}
```

Right — `) {` on a new line:

```java
public ResponseEntity<Result<OrderResponse>> place(
        @AuthenticationPrincipal UUID userId,
        @Valid @RequestBody OrderRequest req
) {
    return orderService.placeOrder(userId, req).toResponseEntity();
}
```

Right — wrapped call:

```java
Page<Order> orders = orderRepository.findByUserIdAndStatusAndCreatedAtBetween(
    userId,
    OrderStatus.PENDING,
    start,
    end,
    pageable
);
```

Right — constructor:

```java
public OrderServiceImpl(
        UserRepository userRepository,
        OrderRepository orderRepository,
        NotificationService notificationService
) {
    this.userRepository = userRepository;
    this.orderRepository = orderRepository;
    this.notificationService = notificationService;
}
```

### 8. Prefer static imports for utility methods

When a method is used purely as a verb (`isNull(x)`, `assertThat(x)`, `mock(Foo.class)`), static-import it. Reading `isNull(user)` is shorter and matches how the code is meant to be read; `Objects.isNull(user)` adds a class prefix that carries no extra meaning at the call site.

- Prefer `import static foo.bar.Baz.method;` whenever the method is used as a stand-alone verb at the call site.
- Apply to (non-exhaustive):
  - `java.util.Objects.isNull` / `nonNull` / `requireNonNull` (see §5 — this is the canonical example, repo already follows this pattern).
  - `java.util.stream.Collectors.toList` / `toMap` / `groupingBy` / `joining`.
  - `java.util.Arrays.asList`.
  - `java.util.Collections.emptyList` / `emptyMap` / `unmodifiableList`.
  - Test DSLs: `org.assertj.core.api.Assertions.assertThat` / `assertThatThrownBy`, `org.mockito.Mockito.when` / `mock` / `verify` / `any`, `org.junit.jupiter.api.Assertions.*` (individually).
  - Constants used as verbs / values in expressions: `java.time.temporal.ChronoUnit.SECONDS`, `java.nio.charset.StandardCharsets.UTF_8`.
- Do not static-import when the method name would collide with another import in the same file. In that case keep the qualifier on the less-frequent caller, or pick the one whose intent is clearest unqualified.
- Do not static-import when the class prefix carries domain meaning at the call site. `OrderStatus.PENDING` is clearer than a bare `PENDING`; keep the type.
- Follow §2 (import order) — static imports go first, alphabetically, no wildcards.
- This rule defers to §2: even when static-importing is preferred, never use `import static foo.Bar.*;` to bring in a whole namespace.

Wrong — qualified at every call site:

```java
import java.util.Objects;
import java.util.stream.Collectors;

if (Objects.isNull(user)) { ... }
List<String> ids = orders.stream()
    .map(Order::getId)
    .collect(Collectors.toList());
```

Right — static imports, names read like verbs:

```java
import static java.util.Objects.isNull;
import static java.util.stream.Collectors.toList;

if (isNull(user)) { ... }
List<String> ids = orders.stream()
    .map(Order::getId)
    .collect(toList());
```

Right — test DSL (matches the AssertJ + Mockito pattern already in this repo):

```java
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Test
void placeOrder_returns404_whenUserMissing() {
    when(userRepository.findById(userId)).thenReturn(Optional.empty());

    Result<OrderResponse> result = service.placeOrder(userId, req);

    assertThat(result.isSuccess()).isFalse();
    assertThat(result.getHttpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
}
```

Exception — name collision across packages, keep the qualifier:

```java
// Both libraries expose a top-level `assertThat` — static-importing both is ambiguous.
import static org.assertj.core.api.Assertions.assertThat;
import org.hamcrest.MatcherAssert;   // keep qualified

@Test
void demo() {
    assertThat(user.getName()).isEqualTo("alice");                 // AssertJ (preferred, static-imported)
    MatcherAssert.assertThat(user.getEmail(), endsWith("@workspace"));  // Hamcrest (qualified — no collision)
}
```

Exception — name collision inside the same file forces qualification on one side:

```java
// java.util.Date and java.sql.Date both exist; static-importing helpers from one
// while qualifying the other is fine, but do not static-import both.
import java.util.Date;
import java.sql.Date as SqlDate;   // not valid in Java; use fully-qualified usage instead

// Right — keep the less-common one fully qualified at the use site:
import java.util.Date;

void example() {
    Date now = new Date();
    java.sql.Date dob = java.sql.Date.valueOf(LocalDate.of(1990, 1, 1));
}
```

Exception — class prefix carries meaning, keep it:

```java
// Wrong — bare PENDING loses the enum type and reads as a free-floating constant.
import static com.example.order.OrderStatus.PENDING;
if (PENDING == status) { ... }

// Right — the enum prefix is documentation.
if (OrderStatus.PENDING == status) { ... }
```

Notes:

- IntelliJ → Settings → Editor → Code Style → Java → Imports → add `java.util.Objects`, `java.util.stream.Collectors`, `org.assertj.core.api.Assertions`, `org.mockito.Mockito`, `org.mockito.ArgumentMatchers` to *Packages to Use Import with '*'* with the count set high (§2) — this gives you the static-import suggestion on auto-complete without ever expanding to a wildcard.
- When introducing a new static import to a file, also follow §2: sort alphabetically and keep the blank line between the static block and the non-static block.

### 9. String blank checks: `StringUtils.isBlank` / `isNotBlank`, not manual null/empty

Use `org.apache.commons.lang3.StringUtils.isBlank` and `isNotBlank` (static-imported) for String emptiness and blank checks. Apache Commons Lang3 is already on the build, and the codebase already uses it (`TrackingSessionServiceImpl` static-imports `isBlank`). A manual `s == null || s.isEmpty()` misses whitespace-only strings, repeats the same idiom inconsistently across services, and re-introduces the wrong-side-null risk §4/§5 exist to remove.

- Import statically: `import static org.apache.commons.lang3.StringUtils.isBlank;` and `import static org.apache.commons.lang3.StringUtils.isNotBlank;` (see §8).
- Use `isBlank(value)` instead of `value == null || value.isEmpty()` and instead of `value == null || value.trim().isEmpty()`.
- Use `isNotBlank(value)` instead of `value != null && !value.isEmpty()`.
- `isBlank` treats `null`, `""`, and whitespace-only (`"   "`) all as blank — this is almost always the intent for user-supplied or config-supplied strings. When you genuinely mean "empty but not whitespace", use `isEmpty`/`isNotEmpty` from the same class and say so in a comment.
- Composes with §5: for a String, prefer `isBlank(s)` over `isNull(s) || s.isEmpty()`. Reserve `isNull/nonNull` (§5) for non-String references.
- Applies in `if`, ternary, `Stream.filter`, guard clauses, `assert*`.
- Follow §2 import order and §8 static-import preference — `StringUtils.*` is never wildcard-imported.

Wrong — manual null/empty, misses whitespace, inconsistent:

```java
if (code == null || code.isEmpty()) {
    return ResultBuilder.badRequest(TrackingDataErrors.codeRequired());
}
if (domain != null && !domain.trim().isEmpty()) {
    cookie.setDomain(domain);
}
return name == null || name.isEmpty() ? "guest" : name;
```

Right — `StringUtils.isBlank` / `isNotBlank`, whitespace-safe:

```java
import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.apache.commons.lang3.StringUtils.isNotBlank;

if (isBlank(code)) {
    return ResultBuilder.badRequest(TrackingDataErrors.codeRequired());
}
if (isNotBlank(domain)) {
    cookie.setDomain(domain);
}
return isBlank(name) ? "guest" : name;
```

Right — composing with §5 (String vs non-String):

```java
// String → StringUtils
if (isBlank(pepper)) { ... }

// non-String reference → Objects (§5)
if (isNull(trackingCode)) { ... }
```

Authority: standard-tier. Enforced at code review (Check 3 "Language standards") alongside §5 (`isNull`/`nonNull`) and §8 (static imports).

### 10. No `Assert.*` for input validation — throw an explicit, handleable exception

Spring's `org.springframework.util.Assert` (and Guava `Preconditions`) read as a one-liner guard, but they are the wrong tool for validating inputs a caller can actually hit. `Assert` reads as "this can never happen" — an internal invariant — so using it on a method argument hides that the value is caller-controlled, and it throws a generic `IllegalArgumentException`/`IllegalStateException` with no way for the caller to tell *which* check failed. Validate caller-controlled inputs with an explicit `if` + a thrown, documented exception so the contract is visible and the caller can catch it.

- For argument null/blank guards, write the explicit throw and compose §5 (`isNull`) / §9 (`isBlank`):
  - `if (isNull(data)) { throw new IllegalArgumentException("data must not be null"); }`
- Reserve `Assert.*` for genuinely unreachable internal state — and even then, an explicit throw is clearer. Do not reach for `Assert` to validate method parameters, request fields, or config a caller supplies.
- Bean-level config validation belongs on the `@Validated @ConfigurationProperties` holder (`frameworks/spring-boot.md` §6) as `@NotBlank`/`@Size`/custom constraints — not an `Assert` in a consumer's `@PostConstruct`.
- Expected, recoverable validation failures inside a service flow do not throw at all — they return through the `ResultBuilder` envelope (`frameworks/spring-boot.md` §2). `Assert` is never the path for those.
- `@throws` on the method Javadoc documents every exception the guard can raise, so the caller knows what to handle.

Wrong — `Assert` on caller-controlled inputs (generic, reads as "impossible", caller can't distinguish):

```java
public static String hmacSha256Hex(byte[] data, byte[] key) {
    Assert.notNull(data, "data must not be null");
    Assert.notNull(key, "key must not be null");
    return computeHmac(data, key);
}
```

Right — explicit throws the caller can handle, composed with §5:

```java
public static String hmacSha256Hex(byte[] data, byte[] key) {
    if (isNull(data)) {
        throw new IllegalArgumentException("data must not be null");
    }
    if (isNull(key)) {
        throw new IllegalArgumentException("key must not be null");
    }
    return computeHmac(data, key);
}
```

Authority: standard-tier. Enforced at code review (Check 3 "Language standards").

### 11. Keep diffs minimal — no drive-by reformatting

A feature or fix PR changes only the lines its behaviour requires. Re-wrapping a one-liner, re-indenting a boolean chain, re-spacing a lambda, or shuffling blank lines in code you did not functionally touch buries the real change, forces every reviewer to mentally diff out the noise, and is exactly what produces "revert this formatting" / "changes not required, please revert" review comments.

- Touch a line only when its behaviour changes. If a hunk is whitespace- or layout-only, drop it before committing.
- Your IDE/formatter reformatting neighbouring lines on save is not a reason to ship those hunks — revert them.
- Whitespace-only and pure-reformat changes to otherwise-untouched files in a behaviour PR are rejected.
- The lines you *are* already changing must still match the layout standards (§1, §2, §6, §7) — fix those, never their untouched neighbours.
- A file that genuinely needs reformatting gets its own clearly-labelled formatting-only commit/PR, reviewed as such.

Wrong — a 2-line behaviour change that also re-wraps and re-indents untouched neighbours (every extra hunk draws a "revert"):

```java
// only the ownership check was needed, but the diff also reformats the .max() and the if-condition
.max((a, b) -> compare(a.getLowerLimit(), b.getLowerLimit()));   // was (a,b) — pure reformat
if (
    remainingBalance.getValue().compareTo(BigDecimal.ZERO) != 0   // re-wrapped untouched condition
        && lessThan(remainingBalance, lowerLimit)
```

Right — change only the behaviour lines; leave the surrounding layout exactly as it was.

Authority: standard-tier. Enforced at code review (Check 3 "Language standards").

### 12. Exclude PII and secrets from `toString` / logging

A DTO, entity, event message, or request/response that carries personally-identifiable or secret data — email, phone number, full name, address, document/KYC number, password, token, OTP, a plaintext tracking/verification code, short links that embed one — must keep those fields out of any generated `toString()`. With Lombok, annotate each such field `@ToString.Exclude` (import `lombok.ToString.Exclude` so it reads as `@Exclude`); never let a `@Data`/`@ToString` class emit them. The reason is concrete: these objects get logged (directly, in a Kafka error, in an exception message, in a `log.info("... {}", event)`), and a single un-excluded field leaks PII/secrets into log aggregation where it is retained and searchable.

- Annotate every PII/secret field `@ToString.Exclude`; leave non-sensitive fields (ids, enums, types, counts, outcomes) in `toString` for debuggability.
- Log identifiers and outcomes, never the sensitive values: `log.info("tracking.sms_dispatched txnId={} provider={} outcome={}", ...)` — not the phone, name, or code.
- Exception messages name *which* field was invalid, never its value (composes with §10).
- The same field set must also be excluded from any analytics/event payload that is not the intended sink.

Wrong — sensitive fields land in `toString` and get logged:

```java
@Data
public class TrackingCodeCreatedEventMessage {
    private String txnId;
    private String recipientPhone;        // PII -> toString -> log
    private String trackingCodePlaintext; // secret -> toString -> log
}
```

Right — exclude PII/secret fields; keep ids in `toString`:

```java
@Data
public class TrackingCodeCreatedEventMessage {
    private String txnId;
    @ToString.Exclude private String recipientPhone;
    @ToString.Exclude private String trackingCodePlaintext;
}
```

Authority: standard-tier. Enforced at code review (Check 3 "Language standards") and security-review for any PII/secret surface.

### 13. Structured logging — shared message constants, keyed reasons, redacted PII

Service logs are operational telemetry, not prose. A failure/outcome log line must be a **stable, greppable event** with structured key=value fields — not an ad-hoc interpolated sentence that drifts per call site. Define the message template once as a `private static final String LOG_*` constant, log the variable part as **placeholder args** (`{}`), express the outcome/reason as a small set of constants (`OUTCOME_*` / a `"snake_case_reason"` token), and **never** put PII or secrets in the line (use a `REDACTED` sentinel or a one-way hash helper).

- One `LOG_<EVENT>` constant per event, reused at every site that emits it — so `grep tracking.status_viewed` finds them all and the field shape is identical.
- Pass the reason/outcome as an argument, not by string-concatenating it into the message: `log.warn(LOG_STATUS_VIEWED_FAIL, "txn_not_found")`, not `log.warn("status view failed: txn not found for " + id)`.
- Redact PII/secrets at the log boundary — `REDACTED` constant, or a hash helper (`txnHash(...)`). Composes with §12.
- Pick the level by audience: expected client-driven failures `warn`, success/normal flow `info`/`debug`.

Wrong — ad-hoc, unkeyed, leaks the id, not greppable:

```java
log.info("status view failed because txn " + txnId + " was not found");
```

Right — shared constant, keyed reason, redacted:

```java
private static final String LOG_STATUS_VIEWED_FAIL = "tracking.status_viewed outcome={} txnId=REDACTED";
...
log.warn(LOG_STATUS_VIEWED_FAIL, "txn_not_found");
```

Authority: standard-tier. Enforced at code review (Check 3 "Language standards").

### 14. Custom exceptions extend the project base exception, not raw `RuntimeException`

A domain/utility exception must extend the shared base `com.example.api.common.exceptions.AppException` (not bare `RuntimeException`/`IllegalStateException`), so it carries the uniform `HttpStatus` + error-enum/`DataError` payload the global handler maps to a `ResultBuilder` response — one consistent error contract across the service. Extending raw `RuntimeException` bypasses that mapping and yields an opaque 500 with no structured body.

- New exceptions `extends AppException`; call `super(<HttpStatus>, <ErrorEnum>, params…)` per the base constructor (follow an existing one such as `TransactionAbortException` as the reference shape).
- Composes with §10: validate caller inputs by throwing an explicit, *handleable* exception — and that exception should be a `AppException` subtype.
- A genuinely internal/unrecoverable invariant may still use `IllegalStateException`, but anything a caller or the HTTP layer can surface goes through `AppException`.

Authority: standard-tier. Enforced at code review (Check 3 "Language standards").

