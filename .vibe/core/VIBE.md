# VIBE

## Framework Philosophy

This repository uses a structured execution model for high-risk work in a single-module Android app.

The core philosophy is:

- plan before editing
- keep ownership boundaries clear
- make changes in the layer that owns the behavior
- review independently
- leave behind artifacts that make future work safer and faster

This is one git repository containing one Android application module (`app`, Kotlin), layered by package under `com.rajmaharjan`: `ble`, `connection`, `routing`, `channel`, `security`, `audio`, `serialization`.
That means the framework still leans on clear boundaries even though everything ships as one app.
It is centered on:

- layer boundaries
- communication and protocol contracts
- shared standards
- explicit risk handling
- repeatable handoff between planning, implementation, review, and recap

The goal is not ceremony for its own sake.
The goal is to reduce avoidable regressions in security, BLE connection/pairing, routing, channel state machines, serialization/protocol changes, persistence/migrations, background services, concurrency, and other cross-cutting changes.

## Lifecycle

The expected lifecycle is:

1. planning
2. implementation
3. review
4. recap

### Planning

Planning starts from the user request.

For non-trivial work, the Project Manager role should convert the request into a planning packet with:

- user story
- business value
- acceptance criteria
- impacted layers
- risks
- implementation tier
- reviewer path

Planning also determines:

- which layer owns the change
- whether the change is local or cross-cutting
- whether the work belongs with junior, mid, lead, or architect level agents
- which standards and local docs apply

### Implementation

Implementation should follow the approved story and acceptance criteria.

The implementer should:

- work inside the correct ownership boundary
- follow the nearest `AGENTS.md`
- use the applicable language and framework standards
- update tests and docs when behavior changes
- escalate if the scope, risk, or ownership changes mid-task

Implementation is expected to stay aligned with the planned layer boundaries and contract assumptions.

### Review

Review is a separate stage, not a quick self-check at the end.

The reviewer checks:

- correctness against the user story
- project guards
- language standards
- framework standards
- regression risk
- missing tests
- rollout or contract risk

Review should be findings-first and should prefer an independent review path when possible.

### Recap

Recap is the closeout stage.

The recap should capture:

- what changed
- which layers or areas were affected
- what was verified
- what residual risks remain
- whether durable docs, memory, or context artifacts should be updated

Recap is how work becomes easier to understand later instead of disappearing into code diffs alone.

## Purpose Of Each Artifact

### `AGENTS.md`

Defines operating rules, repo shape, boundaries, and local override behavior.

Use it to answer:

- what governs this area
- what the ownership boundaries are
- what local constraints override root behavior

### `CLAUDE.md`

Defines how to operate in practice.

Use it to answer:

- what to read first
- how to plan
- how to implement
- how to review
- which commands are commonly used

### `.claude/context/`

Stores human-readable repo and layer reference material.

Use it to answer:

- how a layer is structured
- what interfaces exist
- what data models exist
- what integrations exist
- where risky areas live

### `.claude/standards/`

Stores language and framework standards.

Use it to answer:

- how code in this stack should be shaped
- what boundaries and patterns are preferred
- which anti-patterns should be avoided

### `.claude/agents/roles/`

Defines role behavior.

Use it to answer:

- what PM, implementer, lead, architect, and reviewer roles are supposed to do
- what their decision boundaries are
- when they should escalate

### `.claude/agents/rules/`

Defines routing and review rules.

Use it to answer:

- which implementation tier should take the task
- which review path should be used

### `.vibe/`

Defines process framing, guard interaction, and reusable workflow expectations.

Use it to answer:

- how the repo wants work to flow
- how planning, implementation, review, and recap fit together
- how artifacts reinforce each other

## How Guard Checks Fit Into The Flow

Guard checks are not a separate optional add-on.
They fit into every stage of the lifecycle.

### During Planning

Guards help determine:

- whether the task is higher risk than it first appears
- whether multiple layers or contracts are involved
- whether the implementation tier needs to be raised
- whether reviewer depth needs to increase

### During Implementation

Guards help enforce:

- layer ownership
- contract safety
- standard compliance
- data integrity expectations
- safe behavior in security, BLE connection/pairing, routing, channel state, migrations, and background services

If an implementer discovers a violated guard or hidden risk, the work should escalate rather than continue under the old assumption set.

### During Review

Guards are checked explicitly.

The reviewer should verify that the change:

- matches the story
- respects repo and layer rules
- respects language and framework standards
- does not create hidden rollout or contract risk

### During Recap

Guard outcomes should be reflected in the closeout:

- what was validated
- what remains risky
- what future agents need to remember

## PM, Implementer, And Reviewer Interaction

### PM Role

The PM role is responsible for framing the work.

The PM should:

- translate the user request into a user story
- define business value
- define acceptance criteria
- identify impacted layers
- identify risks
- recommend implementation tier
- recommend reviewer path

The PM sets direction, but does not replace implementation or review.

### Implementer Role

The implementer role is responsible for carrying out the change in the correct layer and ownership boundary.

The implementer should:

- follow the PM-created story
- use the correct stack-role profile
- follow the nearest `AGENTS.md` and standards
- update tests and docs as needed
- escalate if the task becomes broader, riskier, or more ambiguous than planned

The implementer should not silently redefine the story or expand layer boundaries on the fly.

### Reviewer Role

The reviewer role is responsible for independently testing the change against intent, guards, and risk.

The reviewer should:

- review against the story, not just the diff
- evaluate standards and guards
- identify regressions and missing tests
- call out rollout or contract risk
- recommend approval, fixes, or escalation

### Interaction Pattern

The intended interaction is:

1. PM frames the work
2. implementer executes inside that frame
3. reviewer evaluates the result independently
4. recap records what changed and what was verified

If the implementer discovers the story is wrong or incomplete:

- pause
- update the PM framing or escalate
- do not quietly improvise a new scope

If the reviewer discovers that the planned story missed a major boundary or risk:

- escalate to lead or architect as needed
- do not approve just because the code is internally consistent

## Practical Summary

This repo’s framework is built for coordinated, high-signal work in a single-module Android app.

The expected pattern is:

- PM creates the story
- implementer works in the correct ownership boundary
- guards are checked throughout
- reviewer validates independently
- recap records the result

That is the intended vibe of the repository.
