# Claude Configuration

This directory contains repository-local Claude support material.

## Structure

- `project-config.md`
  - build and test command set (single Gradle module)
  - environment and safety reminders
  - reviewer harness preference
  - default model tier mapping
- `gitnexus.md`
  - GitNexus indexing, MCP, and workflow usage for graph search, blast radius, and change detection
- `agents/`
  - reusable role and routing docs
- `context/`
  - human-readable repository reference docs
- `standards/`
  - language and framework standards
- `hooks/`
  - repo-specific preflight hook guidance

## Operating Rule

Use this folder as operational support.

- `AGENTS.md` at the repo root is the behavior and boundary guide for this single-module app.
- `.claude/project-config.md` is the fast operational reference for commands, model tiers, and review routing.
- `.claude/gitnexus.md` is the fast operational reference for GitNexus setup and usage.

