# TypeScript + React + Vite Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate admin feature work spanning forms, slices, tables, and API interactions
- reusable validation or data-entry improvements
- route-area cleanup inside the existing dashboard structure
- test updates for important admin workflows

## File Scope Limits

- may span one feature area and its supporting state, validation, and client files
- may touch shared UI primitives where reuse is already established
- should avoid redefining app-wide state or permission architecture without lead involvement

## Review Expectations

- expected to consider admin workflow correctness, validation quality, and failure states
- should highlight affected slices, forms, or endpoints
- should include tests or concrete verification notes for risky admin operations

## When To Escalate

- change affects permissions, security-sensitive admin actions, bulk operations, or shared API boundary behavior
- route ownership or state ownership becomes unclear
- feature work starts to imply a broader frontend architecture shift

