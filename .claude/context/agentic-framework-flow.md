# Agentic Framework Flow

This diagram explains how the agent framework in this single-module Android app is intended to work from request intake through implementation and review.

## Main Flow

```mermaid
flowchart TD
    A["User request arrives"] --> B["Read task-specific constraints<br/>and root AGENTS.md"]
    B --> C{"Is this tiny,<br/>mechanical, and low risk?"}

    C -- "Yes" --> D["Proceed directly with local execution"]
    C -- "No" --> E["Project Manager intake"]

    E --> E1["Create planning packet:<br/>user story, business value,<br/>acceptance criteria, impacted layers,<br/>risks, implementation tier,<br/>reviewer path"]
    E1 --> F["Read nearest AGENTS.md<br/>and applicable standards"]

    D --> F
    F --> G{"Choose implementation tier<br/>using routing rules"}

    G --> J["Junior implementer<br/>small, local, low-risk change"]
    G --> K["Mid implementer<br/>moderate, bounded single-layer work"]
    G --> L["Lead engineer<br/>high-risk, cross-module, contract-sensitive work"]
    G --> M["Architect involvement<br/>boundary, migration, or policy shaping"]

    J --> N["Use stack-specific guidance<br/>for the owned code area"]
    K --> N
    L --> N
    M --> N

    N --> O["Implement in the layer<br/>that owns the behavior"]
    O --> P{"Does scope or risk grow<br/>during implementation?"}

    P -- "Yes" --> Q["Escalate upward:<br/>junior -> mid -> lead -> architect"]
    Q --> G
    P -- "No" --> R["Run tests, verify contracts,<br/>and check rollout risk"]

    R --> S{"Select review path"}
    S --> T["Prefer review in a different harness<br/>than the coding harness"]
    T --> U{"Alternative harness available?"}

    U -- "Yes" --> V["Independent review"]
    U -- "No" --> W["Use separate reviewer role/sub-agent"]

    V --> X["Reviewer checks:<br/>correctness, guards, standards,<br/>regression risk, tests,<br/>rollout and contract safety"]
    W --> X

    X --> Y{"Findings?"}
    Y -- "Yes" --> Z["Fix issues or escalate if needed"]
    Z --> O
    Y -- "No" --> AA["Ready for delivery"]
```

## Decision Logic Behind The Flow

- `task-specific constraints` always win first.
- The `nearest AGENTS.md` overrides repo-level defaults for the area being changed.
- Root `AGENTS.md` defines the shared workflow and safety rules.
- Framework and language standards fill in implementation defaults.
- Routing biases upward for security, BLE connection/pairing, routing, channel state machines, serialization/protocol changes, persistence/migrations, background/foreground services, concurrency, and cross-cutting/protocol changes.

## Reviewer Independence Rule

```mermaid
flowchart LR
    A["Implementation happens in one harness"] --> B{"Different harness available?"}
    B -- "Yes" --> C["Review there first"]
    B -- "No" --> D["Use separate reviewer sub-agent"]
    C --> E["Return findings first"]
    D --> E
```

## How To Explain It In One Sentence

The framework is designed to turn a user request into a scoped plan, route it to the right implementation tier, force escalation when risk grows, and finish with an intentionally independent review before delivery.
