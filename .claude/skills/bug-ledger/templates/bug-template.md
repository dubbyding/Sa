---
id: BUG-YYYY-MM-DD-NNN
title: <one short sentence — what's wrong, not what fixed it>
severity: blocker | major | minor | trivial
status: open | resolved | wontfix
introducedBy: <tool-name> | human | unknown
introducedByAgent: <subagent-name-if-any> | n/a
introducedAt: YYYY-MM-DD
introducedIn: <commit-sha or PR url, optional>
detectedBy: self | reviewer-agent | ci | human | user
detectedAt: YYYY-MM-DD
resolvedBy: <empty until resolved>
resolvedByAgent: <empty until resolved>
resolvedAt: <empty until resolved>
resolvedIn: <empty until resolved>
category: typo | logic | security | regression | type-error | content | dependency | ux | other
filesAffected: [path/to/file.ts]
---

## What happened

<2–4 sentences describing the symptom — what the user, build, or reviewer actually saw. Be specific.>

## Root cause

<1–2 paragraphs. What in the code or content actually caused this — the *why*, not just the *where*.>

## How it was caught

<Where detection happened: agent review, CI failure, click-through, user report, etc.>

## Fix

<What changed. Diff summary in prose, not the full diff. Reference commit SHA in `resolvedIn`.>

## Lesson

<One actionable takeaway — the rule, check, or prompt change that would prevent this next time. The most important section. If you can't articulate a lesson, this bug doesn't belong in the ledger.>

