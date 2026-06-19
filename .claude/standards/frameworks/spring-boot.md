# Spring Boot

Status: company-customizable standard

Used in:

- `account-service`
- `authentication-api`
- `couponcode-service`
- `notification-service`
- `transaction-service`
- `userdata-api`

This standard is for the Spring Boot services in this repo. It should be customized to match the team’s preferred level of strictness while preserving the service boundaries and integration patterns already in use.

## Module or Component Structure

- Prefer domain-first packages with clear technical substructure inside each domain:
  - controllers
  - services
  - repositories
  - models and DTOs
  - mappers
  - config
- Keep integration-heavy code in explicit boundaries such as:
  - `restclients/`
  - `kafka/`
  - `webhooks/`
  - `migrations/`
  - `jobs/` or scheduler packages
- Controllers should stay as transport edges only.
- Services should own domain workflows, provider orchestration, and state transitions.
- Repositories should stay persistence-focused and should not contain business branching.
- Shared helpers are acceptable when they are narrow and stable, but new domain behavior should not default into generic utility packages.

## State Management Guidance

- Spring services should treat persistence-backed domain state as the source of truth.
- Workflow state such as transaction progression, KYC progression, or payout status should be modeled explicitly in service and FSM layers instead of inferred from scattered flags.
- If multiple async sources can update the same entity, document precedence between:
  - synchronous API writes
  - Kafka events
  - webhook callbacks
  - schedulers or retry jobs
- Do not let provider transport statuses become the only state model. Map them into local domain states intentionally.

## Routing Guidance

- Route layout should reflect audience and scope:
  - user-facing controllers
  - admin controllers
  - internal controllers
  - webhook endpoints
  
- Keep base paths stable and domain-oriented.
- New endpoints should land in the service that owns the data and business rule, not the service that merely has a nearby HTTP stack.
- Internal endpoints should be clearly separated from public or user-facing ones, both in path design and security configuration.
- Webhook routes should be isolated and easy to audit.

## Validation Patterns

- Validate request DTOs at the edge with bean validation and explicit request models.
- Add service-layer guard checks when validation depends on authenticated context, ownership, workflow state, or cross-entity rules.
- Provider callbacks and internal events should still be validated even when they originate from trusted systems.
- Validation that protects money movement, auth scope, or data ownership should be duplicated at the correct boundary rather than assumed from an upstream caller.
- When a request is rejected intentionally, return a domain-appropriate response shape instead of relying on a generic unhandled exception.

## API Boundary Rules

- Controllers expose contracts. Services own decisions. Repositories own storage.
- Downstream provider SDKs and REST clients should not leak raw transport models into controllers unless that contract is intentionally externalized.
- Internal service-to-service calls should use dedicated DTOs or contract models rather than reusing public request types blindly.
- Kafka listeners and webhook handlers are boundary adapters and should delegate quickly to service logic.
- Migration scripts and background jobs must not bypass core business rules unless the exception is deliberate and documented.
- If a change touches an API boundary, review its effect on:
  - auth
  - idempotency
  - event publication
  - persistence shape

## Testing Patterns

- Controller tests should cover:
  - request validation
  - auth and scope behavior
  - expected response shape
- Service tests should cover:
  - success path
  - invalid state path
  - provider or downstream failure path
  - duplicate or replay behavior where relevant
- Add integration tests when behavior depends on security config, application wiring, profile config, Kafka serialization, or persistence behavior.
- Webhook and event-driven flows should include replay and out-of-order delivery coverage for risky domains.
- Migration logic should be tested against representative data states when the migration changes money, identity, or ownership data.

## Anti-Patterns to Avoid

- Fat controllers with embedded business logic
- Repository methods that implement workflow policy
- Public, admin, internal, and webhook routes mixed together without clear boundary intent
- Provider-specific logic copied into multiple services without a clear owner
- Silent retries or swallowed exceptions in financial or auth-sensitive flows
- Validation only at the UI or caller layer for security-critical rules

## Backend KT Standard — Spring Boot Rules

Authority: standard-tier. Enforced at code review (Check 4 "Framework standards"). See also `languages/java.md` for the language-level companion rules (no blank lines in function bodies, import order, parameter order, Yoda comparisons, 100-char line cap, wrapped signature layout, `isNull`/`nonNull`, `StringUtils.isBlank`, explicit-exception input validation over `Assert`, and minimal-diff / no drive-by reformatting).

### 1. Services: interface + impl, with Javadoc

Every service is split into a public interface and a package-private implementation. The interface is the contract; the impl is the wiring. Callers depend on the interface, never on the impl.

- For every service, create two files:
  - `FooService` — public interface.
  - `FooServiceImpl` — `@Service` class implementing it.
- Javadoc lives on the interface, not the impl. The contract is what callers and reviewers read.
- Once the public method body is complete, extract private helpers in the impl whenever the "no blank lines in function bodies" rule (see `languages/java.md`) would otherwise force a blank.
- Every private helper also gets Javadoc — short, focused on why the helper exists and what it returns.
- Impl class is package-private (`class OrderServiceImpl`, not `public class`). Only Spring and the same package construct it. Callers from other packages depend on the interface.
- Public interface methods do not need "see interface" Javadoc on the impl — `@Override` already links them.
- Private helper Javadoc is short: one-line summary plus `@param` / `@return` / `@throws`. Do not paste the public contract prose.
- Test doubles (`Mockito.mock(OrderService.class)`) target the interface.

`OrderService.java` — interface (Javadoc here):

```java
package com.example.order;

public interface OrderService {

    /**
     * Place a new order for the given user.
     *
     * @param req validated order request; must reference an existing user
     * @return the persisted order projected to the response shape
     * @throws NotFoundException if the user in {@code req} does not exist
     */
    OrderResponse placeOrder(OrderRequest req);
}
```

`OrderServiceImpl.java` — impl (no Javadoc on the public method; private helpers get Javadoc):

```java
package com.example.order;

@Service
@RequiredArgsConstructor
class OrderServiceImpl implements OrderService {

    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final NotificationService notificationService;

    @Override
    public OrderResponse placeOrder(OrderRequest req) {
        User user = loadUser(req.userId());
        Order saved = persistOrder(user, req);
        notificationService.notifyOrderPlaced(saved);
        return OrderMapper.toResponse(saved);
    }

    /**
     * Load the user that owns the order, or fail fast if missing.
     *
     * @param userId user id from the validated request
     * @return the managed {@link User} entity
     * @throws NotFoundException if no user matches {@code userId}
     */
    private User loadUser(UUID userId) {
        return userRepository.findById(userId)
            .orElseThrow(() -> new NotFoundException("user"));
    }

    /**
     * Build and persist the {@link Order} entity from the request.
     *
     * @param user owning user, already loaded
     * @param req  validated order request
     * @return the persisted order with id and audit fields populated
     */
    private Order persistOrder(User user, OrderRequest req) {
        Order order = new Order();
        order.setUser(user);
        order.setAmount(req.amount());
        return orderRepository.save(order);
    }
}
```

### 2. Always return through `ResultBuilder`

The codebase has a single response envelope — `Result<T>` — produced by `ResultBuilder`. It carries `success`, `httpStatus`, `data`, `errors`, `pagination`, and an ISO-formatted `time`. Bypassing it fragments the FE error contract (`IGenericErrorResponse`) and breaks the BE↔FE protocol.

- Services return `Result<T>` built via `ResultBuilder.*` static factories — never a raw entity, raw `ResponseEntity`, or a hand-built `new Result<>(...)`.
- Controllers return `ResponseEntity<Result<T>>` by calling `service.x(...).toResponseEntity()` on the service's `Result<T>`.
- Validation failures flow through the same envelope — return `ResultBuilder.badRequest(dataError)` (or the right 4xx factory) from the service. Do not throw from a service for an expected validation failure; reserve exceptions for unrecoverable invariants and let `GlobalExceptionHandler` wrap them.
- Successful list / page responses use `ResultBuilder.fromPage(page)` so pagination metadata is populated automatically.
- No `ResponseEntity.ok(...)` / `ResponseEntity.status(...).body(...)` in controllers — the envelope (`success`, `time`, `errors[]`) is mandatory.
- `Result<T>.toResponseEntity()` already maps `httpStatus` onto the HTTP response — controllers never set status manually.
- `@Valid` + `@Validated` continue to work — `MethodArgumentNotValidException` is converted to a `Result` envelope by `GlobalExceptionHandler`. Use bean-validation annotations for shape checks; use `ResultBuilder.badRequest(...)` for cross-field / business-rule validation.
- For chained service calls where a downstream service returns a failed `Result<X>`, propagate it with `ResultBuilder.withErrors(downstream)` — do not unwrap and re-wrap manually.
- Tests assert on `result.isSuccess()`, `result.getHttpStatus()`, `result.getData()`, `result.getErrors()` — never on a raw `ResponseEntity`'s body type.

Factory cheat-sheet:

| Need | Call |
|------|------|
| 200 with body | `ResultBuilder.success(dto)` |
| 200 no body | `ResultBuilder.success()` |
| 201 with body | `ResultBuilder.created(dto)` |
| 200 paged | `ResultBuilder.fromPage(page)` |
| 400 validation | `ResultBuilder.badRequest(dataError)` |
| 401 / 403 / 404 | `ResultBuilder.unauthorized(...)` / `forbidden(...)` / `notFound(...)` |
| 500 | `ResultBuilder.internalError(...)` |
| Re-wrap a downstream `Result` failure | `ResultBuilder.withErrors(other)` |

Wrong — raw entity from service, raw `ResponseEntity` from controller:

```java
// service
public Order placeOrder(OrderRequest req) {
    return orderRepository.save(...);
}

// controller
@PostMapping
public ResponseEntity<Order> place(@RequestBody OrderRequest req) {
    return ResponseEntity.ok(orderService.placeOrder(req));
}
```

Wrong — service throws on validation:

```java
public Order placeOrder(OrderRequest req) {
    if (req.amount().signum() <= 0) {
        throw new IllegalArgumentException("amount must be positive");
    }
    ...
}
```

Right — service returns `Result<T>`, validation flows through the envelope:

```java
// OrderService.java
public interface OrderService {

    /**
     * Place a new order for the given user.
     *
     * @param userId owning user id
     * @param req    validated order request
     * @return {@link Result} with the persisted order on success, or 400/404 on validation/lookup failure
     */
    Result<OrderResponse> placeOrder(UUID userId, OrderRequest req);
}

// OrderServiceImpl.java
@Override
public Result<OrderResponse> placeOrder(UUID userId, OrderRequest req) {
    if (req.amount().signum() <= 0) {
        return ResultBuilder.badRequest(
            new DataError("amount", "must be positive"));
    }
    Optional<User> user = userRepository.findById(userId);
    if (user.isEmpty()) {
        return ResultBuilder.notFound(new DataError("user", "not found"));
    }
    Order saved = persistOrder(user.get(), req);
    notificationService.notifyOrderPlaced(saved);
    return ResultBuilder.created(OrderMapper.toResponse(saved));
}
```

Right — controller is a one-liner:

```java
@PostMapping
public ResponseEntity<Result<OrderResponse>> place(
        @AuthenticationPrincipal UUID userId,
        @Valid @RequestBody OrderRequest req
) {
    return orderService.placeOrder(userId, req).toResponseEntity();
}
```

Right — paged list:

```java
@Override
public Result<List<OrderResponse>> listOrders(UUID userId, Pageable pageable) {
    Page<OrderResponse> page = orderRepository.findByUserId(userId, pageable)
        .map(OrderMapper::toResponse);
    return ResultBuilder.fromPage(page);
}
```

### 3. Use Lombok `@RequiredArgsConstructor` for DI

Spring beans take their collaborators through constructor injection. Don't hand-write the constructor — let Lombok generate it from `final` fields. This removes boilerplate that drifts out of sync the moment a field is added or renamed.

- For any class with dependencies injected by the Spring container (`@Service`, `@Component`, `@Repository`, `@RestController`, `@Configuration`):
  - Declare each dependency as a `private final` field.
  - Annotate the class with `@RequiredArgsConstructor`.
  - Do not write the constructor manually. Do not annotate with `@Autowired` on the field or on a manual constructor.
- Use `@RequiredArgsConstructor` (not `@AllArgsConstructor`) so only `final` (and `@NonNull`) fields participate — non-injected fields stay out.
- Use `@NoArgsConstructor` alongside it only when JPA / Jackson genuinely requires it (entities, certain DTOs).
- For non-Spring helper classes, the same rule applies: prefer `@RequiredArgsConstructor` over a hand-written constructor when every field is `final`.
- `@Autowired` on a single-constructor class is redundant since Spring 4.3. Drop it.
- `private final` is required — `@RequiredArgsConstructor` only generates parameters for `final` (and `@NonNull`) fields.
- Field injection (`@Autowired private X x;`) is forbidden — it breaks immutability, hides dependencies, and can't be unit-tested without reflection.
- For optional dependencies use `Optional<T>` or `ObjectProvider<T>` as a `final` field — still constructor-injected. Do not reach for `@Autowired(required = false)` on a field.
- Lombok 1.18.x is already on the build; no new dep required. Make sure IntelliJ has the Lombok plugin enabled so generated constructors are visible to navigation.

Wrong — manual constructor + field `@Autowired`:

```java
@Service
public class OrderServiceImpl implements OrderService {

    @Autowired
    private UserRepository userRepository;

    private OrderRepository orderRepository;
    private NotificationService notificationService;

    @Autowired
    public OrderServiceImpl(
            OrderRepository orderRepository,
            NotificationService notificationService
    ) {
        this.orderRepository = orderRepository;
        this.notificationService = notificationService;
    }
    ...
}
```

Right — final fields + `@RequiredArgsConstructor`:

```java
@Service
@RequiredArgsConstructor
class OrderServiceImpl implements OrderService {

    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final NotificationService notificationService;
    ...
}
```

Right — entity needing a no-args ctor for JPA, plus a Lombok all-args for code paths:

```java
@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Order {
    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne
    private User user;

    private BigDecimal amount;
}
```

Right — controller:

```java
@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    ...
}
```

### 4. Proper Swagger / OpenAPI docs are mandatory

The repo uses `springdoc-openapi` 2.5.0 (`org.springdoc:springdoc-openapi-starter-webmvc-ui`). The live spec is served at `GET /api/v1/api-docs` and the Swagger UI at `/api/v1/swagger-ui`. The FE consumes this spec; missing or wrong docs become wrong client behaviour.

Every public REST endpoint declares all of the following:

- `@Tag` at the controller class level — group + short description.
- `@Operation` on the method — `summary` (short) and `description` (longer; what it does, side effects, auth needs).
- `@ApiResponses` with every status the endpoint can return — at minimum the success status and the realistic 4xx (400 / 401 / 403 / 404 / 409). Generic 500 lives on `GlobalExceptionHandler`.
- `@Parameter` on every path / query / header parameter — `description`, `example`, `required`. `@PathVariable` and `@RequestParam` annotations stay; the swagger annotation sits beside them.
- `@Schema` on every DTO field — `description`, `example`, `requiredMode`, `accessMode` (`READ_ONLY` for response-only fields). DTOs that are exclusively requests or responses are marked with `@Schema(name = "OrderRequest", description = "...")` at the type level.
- Security: protected endpoints declare `@SecurityRequirement(name = "bearerAuth")`. Public endpoints (in `WHITE_LIST_URL`) declare `@SecurityRequirements({})` so the spec doesn't claim auth is required.

If an endpoint takes a request body, the body's DTO must have field-level `@Schema` annotations — Swagger UI's "Try it out" example is generated from those, and an empty example confuses FE integrators.

Additional rules:

- `@AuthenticationPrincipal` parameters use `@Parameter(hidden = true)` — they are populated by Spring, not the client, and must not appear in the spec.
- Do not hand-write OpenAPI YAML. The spec is generated from annotations; YAML drift is what FE bug reports always trace back to.
- Pre-PR pre-flight: boot the app, hit `GET /api/v1/api-docs`, scan the diff for the new endpoint. If a field is missing `description`/`example`, fix the annotation, not the spec.
- Reviewer Check 4 (framework standards) blocks PRs where a new endpoint has no `@Operation` / `@ApiResponses` or a new DTO field has no `@Schema`.
- For deprecations, use `@Operation(deprecated = true)` and `@Schema(deprecated = true)` so the FE sees the field/endpoint as deprecated in Swagger UI before removal.

Wrong — bare controller, no docs:

```java
@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    public ResponseEntity<Result<OrderResponse>> place(
            @AuthenticationPrincipal UUID userId,
            @Valid @RequestBody OrderRequest req
    ) {
        return orderService.placeOrder(userId, req).toResponseEntity();
    }
}
```

Right — full docs:

```java
@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
@Tag(name = "Orders", description = "Place, list, and cancel customer orders.")
@SecurityRequirement(name = "bearerAuth")
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    @Operation(
        summary = "Place a new order",
        description = """
            Creates a new order for the authenticated user. Triggers a notification \
            on success. Returns 400 if the amount is non-positive, 404 if the user \
            no longer exists.
            """
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "201",
            description = "Order placed",
            content = @Content(schema = @Schema(implementation = OrderResponse.class))
        ),
        @ApiResponse(responseCode = "400", description = "Validation failed"),
        @ApiResponse(responseCode = "401", description = "Missing or invalid bearer token"),
        @ApiResponse(responseCode = "404", description = "User not found")
    })
    public ResponseEntity<Result<OrderResponse>> place(
            @Parameter(hidden = true) @AuthenticationPrincipal UUID userId,
            @Valid @RequestBody OrderRequest req
    ) {
        return orderService.placeOrder(userId, req).toResponseEntity();
    }
}
```

DTO with field-level `@Schema`:

```java
@Schema(name = "OrderRequest", description = "Payload for placing a new order.")
public record OrderRequest(
    @Schema(
        description = "Order amount in the user's currency.",
        example = "49.99",
        requiredMode = Schema.RequiredMode.REQUIRED
    )
    @NotNull
    @Positive
    BigDecimal amount,

    @Schema(
        description = "ISO-4217 currency code.",
        example = "NPR",
        requiredMode = Schema.RequiredMode.REQUIRED
    )
    @NotBlank
    String currency,

    @Schema(
        description = "Optional buyer note shown to the seller.",
        example = "Please ship before Friday.",
        requiredMode = Schema.RequiredMode.NOT_REQUIRED
    )
    String note
) {}
```

Path / query parameter docs:

```java
@GetMapping("/{orderId}")
@Operation(summary = "Fetch a single order by id")
@ApiResponses({
    @ApiResponse(responseCode = "200", description = "Order found"),
    @ApiResponse(responseCode = "404", description = "Order not found")
})
public ResponseEntity<Result<OrderResponse>> get(
        @Parameter(description = "Order id", example = "9f1c…", required = true)
        @PathVariable UUID orderId
) {
    return orderService.getOrder(orderId).toResponseEntity();
}
```

Public endpoint — no auth:

```java
@PostMapping("/login")
@Operation(summary = "Exchange credentials for a JWT")
@SecurityRequirements({})   // overrides class-level bearer requirement
public ResponseEntity<Result<LoginResponse>> login(
        @Valid @RequestBody LoginRequest req
) {
    return authenticationService.login(req).toResponseEntity();
}
```

### 5. Errors: domain enum + `DataError` + i18n bundle (no literal strings)

Every error returned from a service is built from a **domain error enum** through `DataErrorBuilder.localized(...)`, with the human-readable text resolved at build time from the i18n resource bundle. Literal English error strings inside service code, controllers, or exceptions are not allowed. This is the only way a `DataError` reaches `Result.failure(...)` or the `GlobalExceptionHandler`.

Why: error text is not part of the service contract. It is locale-, brand-, and copy-team-owned. Hard-coded strings drift between services, leak partial English into the FE, and force code changes to fix typos. The enum is the contract; the bundle is the copy.

**Anatomy — five pieces, all required:**

1. **A domain error enum.** One enum per bounded module (auth, transaction, payment-mode, …). Values are `SCREAMING_SNAKE_CASE`. The enum lives near the module it serves: `com.example.api.<module>.constants.<Module>Errors` (or `.enums` if the module already uses that package). When a module has multiple error families, group them as nested enums inside a single `interface <Module>DataErrors` (see `com.example.api.paymentmode.constants.PaymentModeDataErrors` for the canonical example with `PaymentModeErrors`, `ClientPaymentModeErrors`, `PaymentStructureErrors`).
2. **A resource-bundle entry per enum value.** Key format is `<EnumSimpleClassName>.<ENUM_VALUE>=<message text>` and lives in `src/main/resources/i18n/error-messages.properties` (and locale variants `error-messages_en.properties`, `error-messages_en_US.properties`, etc.). Placeholders use `MessageFormat` syntax — `{0}`, `{1}`, `{2}` — and apostrophes are doubled (`''`) because MessageFormat treats a single apostrophe as an escape. The key naming is not optional: `DataErrorBuilder.localized(...)` derives it as `enum.getClass().getSimpleName() + "." + enum.name()`.
3. **A `DataError` factory in the module's builder catalog.** The catalog is a class (or interface, for static-only contents) named `<Module>DataErrors` / `<Module>ErrorBuilder` / `<Module>Errors`. It exposes:
   - `public static final DataErrorBuilder XXX_ERROR = DataErrorBuilder.localized(<Enum.VALUE>).statusCode(...).fromErrorBundle();` for the no-params case (one allocation, reusable template).
   - `public static DataError xxxError(String paramA, String paramB) { return DataErrorBuilder.localized(...).statusCode(...).params(paramA, paramB).fromErrorBundle().build(); }` for the parameterized case.
   - Construction always ends in `.fromErrorBundle().build()` (or `.fromMessageBundle()` only for user-facing notification copy that lives in `messages.properties` rather than `error-messages.properties`).
4. **The shared `DataError` and `DataErrorBuilder`** at `com.example.api.<package>.query.DataError` / `DataErrorBuilder`. Do not create per-module copies of these — every service already has them.
5. **`MessageSource` wired in `AppConfig`.** A `ReloadableResourceBundleMessageSource` with basenames `classpath:i18n/messages`, `classpath:i18n/error-messages`, `classpath:i18n/validation-messages`, `UTF-8` encoding, `setCacheSeconds(3600)`. The validator (`LocalValidatorFactoryBean`) calls `setValidationMessageSource(messageSource())` so `@Constraint` messages also localize. New services must mirror this exact config — drift here causes silent fallback to `???key???` rendering in production.

**Service call shape (canonical):**

```java
@Service
@RequiredArgsConstructor
public class ClientFeesServiceImpl implements ClientFeesService {

    private final ClientFeesRepository repository;

    @Override
    public Result<ClientFee> findById(String id) {
        return repository.findById(id)
            .map(ResultBuilder::ok)
            .orElseGet(() -> ResultBuilder.failure(
                ClientFeesDataErrors.feeNotFound(id)   // returns DataError, message already resolved
            ));
    }
}
```

Controllers never construct `DataError`s themselves. They call services and forward `Result.toResponseEntity()`. The `GlobalExceptionHandler` reuses the same builders (`CommonErrorBuilder.NOT_FOUND_ERROR.build()`, `localized(CommonErrors.INVALID_PARAMETER_VALUE)...`) for framework-level exceptions so the failure shape is identical whether the error comes from a service or from Spring.

**Required:**

- a new error condition adds **one enum value + one bundle entry + one catalog method** (or `public static final` template for zero-arg errors). No exceptions.
- the enum value name and the bundle key must match exactly (`enum FooErrors { BAR_BAZ }` → `FooErrors.BAR_BAZ=…`). The build will silently render `???FooErrors.BAR_BAZ???` if they drift — there is no compile-time check.
- `statusCode(...)` is set on every builder. Default zero is a sentinel and propagates into the response.
- parameter order in `.params(...)` matches `{0}`, `{1}`, `{2}` in the bundle — verified by a unit test on every parameterized error (build the `DataError`, assert message string contains all expected substitutions).
- per-service bundle files exist in all relevant locales the service is configured to serve. Adding `error-messages.properties` without an `error-messages_en.properties` is fine **only** when `en` is the configured default and the team accepts the bundle is English-only for now; otherwise add the locale variant.
- `error-messages.properties` is the **only** place error copy lives. `messages.properties` is for user-facing notification / template copy (transaction notifications, referral copy, etc.) and is resolved via `.fromMessageBundle()`. Mixing the two costs reviewer time every PR.
- enum errors travel as `errorCode = <ENUM_NAME>` on the wire; FE pattern-matches on `errorCode`, not `message`. Renaming an enum value is a contract break — treat it like a DTO field rename.

**Wrong — literal strings, no enum, no bundle:**

```java
// service
public Result<Transaction> cancel(String id) {
    return Result.failure(
        new DataError("400", "The transaction cancellation is not allowed.")   // hard-coded English
    );
}

// or worse, in an exception:
public TransactionCannotBeCancelledException(String id) {
    super("Transaction " + id + " cannot be cancelled");                       // string concatenation
    this.error = new DataError("400", "Transaction cannot be cancelled");      // duplicates the message
}
```

This bypasses i18n, breaks FE `errorCode` matching (there is no stable code), and forces a deploy to fix a typo.

**Right — enum + catalog method + bundle:**

```java
// 1) enum in the module: com.example.api.transaction.constants.TransactionErrors
public enum TransactionErrors {
    TRANSACTION_NOT_FOUND,
    TRANSACTION_CANCELLATION_NOT_ALLOWED,
    INVALID_TRANSACTION_STATUS
}

// 2) bundle entry in src/main/resources/i18n/error-messages.properties
TransactionErrors.TRANSACTION_NOT_FOUND=Transaction [{0}] is not found.
TransactionErrors.TRANSACTION_CANCELLATION_NOT_ALLOWED=Transaction [{0}] cannot be cancelled in status ''{1}''.
TransactionErrors.INVALID_TRANSACTION_STATUS=Invalid status ''{0}'' for transaction.

// 3) catalog in the module: com.example.api.transaction.constants.TransactionDataErrors
public interface TransactionDataErrors {

    DataErrorBuilder TRANSACTION_NOT_FOUND_BUILDER =
        DataErrorBuilder.localized(TransactionErrors.TRANSACTION_NOT_FOUND)
            .statusCode(HttpStatus.NOT_FOUND.value())
            .fromErrorBundle();

    static DataError transactionNotFound(String id) {
        return DataErrorBuilder.localized(TransactionErrors.TRANSACTION_NOT_FOUND)
            .statusCode(HttpStatus.NOT_FOUND.value())
            .params(id)
            .fromErrorBundle()
            .build();
    }

    static DataError cancellationNotAllowed(String id, TransactionStatus status) {
        return DataErrorBuilder.localized(TransactionErrors.TRANSACTION_CANCELLATION_NOT_ALLOWED)
            .statusCode(HttpStatus.BAD_REQUEST.value())
            .params(id, status.name())
            .fromErrorBundle()
            .build();
    }
}

// 4) service uses it
@Override
public Result<Transaction> cancel(String id) {
    return repository.findById(id)
        .map(txn -> txn.isCancellable()
            ? ResultBuilder.ok(doCancel(txn))
            : ResultBuilder.<Transaction>failure(
                  TransactionDataErrors.cancellationNotAllowed(id, txn.getStatus())))
        .orElseGet(() -> ResultBuilder.failure(
            TransactionDataErrors.transactionNotFound(id)));
}
```

The catalog stays close to the enum (same package) so a reviewer sees enum, bundle key contract, and consumer in one folder. `CommonErrorBuilder` in `com.example.api.common.utils` is the canonical example for cross-module errors (`NOT_FOUND_ERROR`, `INVALID_CLIENT_ID_ERROR`, `userAccountLockedError()`, …). `PaymentModeDataErrors` in `com.example.api.paymentmode.constants` is the canonical example for module-scoped errors with nested enums.

**`GlobalExceptionHandler` integration:** Spring exceptions (`MethodArgumentNotValidException`, `MethodArgumentTypeMismatchException`, `AccessDeniedException`, `NoHandlerFoundException`, `HttpRequestMethodNotSupportedException`, `AuthenticationException`) all map to `DataError`s through the same builder catalog — `CommonErrorBuilder.FORBIDDEN_ERROR.build()`, `CommonErrorBuilder.NOT_FOUND_ERROR.build()`, `localized(CommonErrors.INVALID_PARAMETER_VALUE).params(value, name).fromErrorBundle().build()`. Adding a new exception handler in `GlobalExceptionHandler` follows the same rule: never `new DataError(code, "string literal")`; always go through the enum + bundle path.

**Reviewer Check 5 (framework standards) — blockers:**

- any `new DataError(...)` call site outside `DataErrorBuilder`, `DataError` itself, or a unit test fixture
- any service / controller / exception that builds a `DataError` without going through `DataErrorBuilder.localized(...)`
- a new error enum value added without a matching bundle entry (and matching value count for placeholders)
- a new error enum value added without a catalog entry / factory method
- a builder call missing `.statusCode(...)` or missing `.fromErrorBundle()` / `.fromMessageBundle()`
- error copy added to `messages.properties` (notification bundle) instead of `error-messages.properties`

### 6. Centralize externalized config in `@Validated @ConfigurationProperties`, not scattered `@Value`

Externalized configuration belongs in one typed, validated `@ConfigurationProperties` holder per service — the `GoatProperties` pattern (`@Configuration @ConfigurationProperties(prefix = "goat") @Validated`, with nested `@Getter @Setter` holders). Scattering `@Value("${...}")` across constructors fragments configuration: the same key is defaulted differently in different files, a missing key fails at first use instead of at boot, types are stringly-typed, and there is no single place to validate invariants. A typed holder fixes all four — keys live in one tree, types are real (`Duration`, `int`, enums), defaults live in `application*.properties`, and `@Validated` + bean-validation fires fail-closed at context bind.

- Prefer a nested holder field read through `goatProperties.getX().getY()` over a constructor `@Value("${x.y}")` parameter.
- The holder is `@Validated`; nested holders that carry constraints are cascaded with `@Valid` so the constraints actually fire on bind (an un-cascaded `@NotNull` on a nested type silently never runs — that looks done but ships fail-open).
- Security- or correctness-critical invariants (a secret's min length, two secrets being distinct, a required URL) are bean-validation constraints ON the holder — `@NotBlank`, `@Size(min = …)`, a custom cross-field `@Constraint` for relationships bean validation has no built-in operator for. The service then fails to START on misconfiguration, in the same place the property is defined. Do not push these checks into an imperative `@PostConstruct` on a consumer — that re-scatters validation onto the wrong class.
- **Bind enums and enum collections directly.** A config value with a fixed value set is typed as the enum (or `Set<MyEnum>` / `List<MyEnum>`), not as a `String` parsed at runtime. Spring binds the enum directly and **fails to start on an invalid value** — fail-fast at boot beats a runtime CSV parser that silently drops or mis-maps tokens. Drop hand-rolled `resolveX(String csv)` parsing in favor of the typed binding. (Where a downstream WIRE contract must tolerate unknown tokens, that tolerance lives in the consumer/deserializer, not in the producer's config binding — the producer config stays fail-fast.)
- Keep `@Value` only for the rare genuinely cross-cutting single value that does not belong to any domain holder (and even then, prefer a holder). Never use `@Value` for a group of related keys.
- `@Qualifier("beanName")` on a bean parameter is NOT a `@Value` — bean qualifiers are unaffected by this rule and stay.

Wrong — scattered `@Value` constructor injection + runtime CSV parsing:

```java
@Component
public class ShortLinkRestClient {

    private final RestTemplate restTemplate;
    private final String apiBaseUrl;

    public ShortLinkRestClient(
            @Qualifier("shortLinkRestTemplate") RestTemplate restTemplate,
            @Value("${tracking.short-link.api-base-url}") String apiBaseUrl
    ) {
        this.restTemplate = restTemplate;
        this.apiBaseUrl = apiBaseUrl;
    }
}

@Service
class NotifierImpl {
    private final Set<Channel> channels;
    NotifierImpl(@Value("${notify.channels}") String csv) {
        this.channels = resolveChannels(csv);   // hand-rolled CSV parse, drops bad tokens silently
    }
}
```

Right — typed `@Validated @ConfigurationProperties` holder + direct enum-Set binding:

```java
@Configuration
@ConfigurationProperties(prefix = "goat")
@Validated
@Getter
@Setter
public class GoatProperties {

    @Valid
    private TransactionTracking tracking;

    @Data
    public static class TransactionTracking {
        @Valid
        private TrackingPepper pepper;
        private ShortLink shortLink;
        private Set<NotificationChannel> notificationChannels;   // enum Set — fails fast on bad value
    }

    @Data
    public static class TrackingPepper {
        @NotBlank @Size(min = 32)
        private String code;
        @NotBlank @Size(min = 32)
        private String session;
        // class-level cross-field @Constraint enforces code != session
    }

    @Data
    public static class ShortLink {
        private String apiBaseUrl;
        private String apiPath;
        private int retryAttempts;
    }
}
```

```java
@Component
@RequiredArgsConstructor
public class ShortLinkRestClient {

    @Qualifier("shortLinkRestTemplate")
    private final RestTemplate restTemplate;
    private final GoatProperties goatProperties;

    private String apiBaseUrl() {
        return goatProperties.getTracking().getShortLink().getApiBaseUrl();
    }
}
```

The in-repo `GoatProperties` (transaction-service) is the canonical "Right" example: one prefixed tree, `@Validated`, `@Valid` cascade, typed `Duration`/`int`/enum fields, pepper constraints that fail boot closed, and `notificationChannels` bound as a `Set<NotificationChannel>`.

Authority: standard-tier. **Reviewer Check 4 (framework standards)** blocks PRs that add a group of related `@Value` keys instead of extending the typed holder, that bind a fixed-value-set config as a `String` parsed at runtime instead of as an enum, or that add a nested validated holder without the `@Valid` cascade that makes its constraints fire.

### 7. Filter in the query, not in memory

A repository lookup that immediately discards rows with a `.filter(...)` should express that predicate as a Spring Data derived-query method instead. Fetching a document only to drop it wastes a round trip, and the intent ("find the one that is not yet expired") reads far better as a method name than as a downstream `Optional`/`Stream` filter. Repositories own storage *and* the predicates the store can evaluate; an `if`/`filter` ladder over already-loaded results is business branching that does not belong on the read path.

- `findById(id).filter(x -> !x.isExpired())` → declare `Optional<X> findByIdAndExpiredFalse(String id)` and call that.
- Applies to boolean flags (`…AndExpiredFalse`, `…AndActiveTrue`), status/field equality (`…AndStatus(Status s)`), and existence — anything Spring Data derives from the method name.
- Keep genuinely complex predicates (date math, cross-field, computed) in the service or a `@Query`. The rule is narrow: do not re-fetch-and-drop on a condition the store can evaluate directly.
- A derived finder is persistence (allowed on the repository); an `if` ladder over results is workflow policy (not allowed on the repository — see "Repositories should stay persistence-focused").

Wrong — fetch then drop in memory:

```java
repository.findById(trackingCodeId)
    .filter(trackingCode -> !trackingCode.isExpired())
    .ifPresentOrElse(tc -> flip(repository, tc), () -> log.debug("no-op"));
```

Right — push the guard into a derived query:

```java
// repository
Optional<TrackingCode> findByIdAndExpiredFalse(String id);

// caller
repository.findByIdAndExpiredFalse(trackingCodeId)
    .ifPresentOrElse(tc -> flip(repository, tc), () -> log.debug("no-op"));
```

Authority: standard-tier. **Reviewer Check 4 (framework standards)** flags a `repository.findX(...).filter(...)` that drops rows on a store-evaluable condition.

### 8. Shared HTTP clients are beans — inject them, do not `new` them in the consumer

A `RestTemplate` / `WebClient` / SDK client that carries bounded timeouts or shared configuration is a `@Bean`, built once in a `@Configuration`, and injected into the consumer (`@Qualifier("…")` when several of the same type exist). A consumer that constructs its own client inside its constructor cannot be handed a `MockRestServiceServer`-bound template (or a mock) in tests, duplicates timeout/config wiring in a leaf class, and hides a shared transport concern where no one looks for it.

- Define the client as a `@Bean` in a `@Configuration`; pull its tunables (timeouts, base config) from the typed config holder (§6), never from `@Value` or inline literals.
- Inject it as a `final` field and let `@RequiredArgsConstructor` (§3) wire it; disambiguate with `@Qualifier` on the field/parameter when more than one bean of that type exists.
- The consumer keeps only request-shaping and guard logic (e.g. an SSRF host check on the configured base URL) — not transport construction.
- Put HTTP-client beans (`RestTemplate` / `WebClient` / SDK clients) in a dedicated transport `@Configuration` — `RestTemplateConfig` or a feature-specific `*RestClientConfig` — **not** in a catch-all `AppConfig`. `AppConfig` is for security/serialization/locale wiring; transport beans scattered there hide a shared concern where no one looks for it. A `sparrowRestTemplate` belongs in `RestTemplateConfig`, not `AppConfig`.

Wrong — client built inside the consumer (untestable, config inlined):

```java
@Component
public class ShortLinkRestClient {

    private final RestTemplate restTemplate;

    public ShortLinkRestClient(@Value("${tracking.short-link.timeout}") Duration timeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) timeout.toMillis());
        factory.setReadTimeout((int) timeout.toMillis());
        this.restTemplate = new RestTemplate(factory);   // can't be mocked in a test
    }
}
```

Right — bean in a config, injected by qualifier, timeout from the holder:

```java
@Configuration
class ShortLinkRestClientConfig {

    @Bean
    RestTemplate shortLinkRestTemplate(GoatProperties goatProperties) {
        Duration timeout = goatProperties.getTracking().getShortLink().getTimeout();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) timeout.toMillis());
        factory.setReadTimeout((int) timeout.toMillis());
        return new RestTemplate(factory);
    }
}

@Component
@RequiredArgsConstructor
public class ShortLinkRestClient {

    @Qualifier("shortLinkRestTemplate")
    private final RestTemplate shortLinkRestTemplate;
    private final GoatProperties goatProperties;
}
```

Authority: standard-tier. **Reviewer Check 4 (framework standards)** flags a bean that `new`s its own shared HTTP client instead of injecting a configured one.

