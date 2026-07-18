---
title: claude-transcript — Project Instructions
---

## What This Is

A Babashka/Clojure CLI tool that converts Claude conversation exports (Code session JSONL and Chat export ZIPs) to Pandoc Markdown. It is a personal utility, feature-complete for its intended use — instructions below are for maintaining and extending it.

It was built under a *don't-read-the-code* stance — directed and verified by behavior rather than by reading the generated Clojure — as the exercise case for a broader inquiry into testing-as-investigation. See `inquiry/README.md` for that background and the write-backs it produced; it is not this project's ongoing focus.

## Process Gates

- **Stop at unit boundaries.** For a nontrivial change, present the behavioral check before moving on to the next one — do not roll several changes together unreleased.
- **Validate behavior at the boundary.** Name what to run and what output demonstrates correctness. Do not substitute "the code looks right" for behavioral evidence.
- **A behavioral claim needs its bisection, not just its trace.** A probe demonstrates exactly what it varied, and nothing more — a passing trace is not evidence for any claim broader than the one input it ran. Before writing a general rule into anything that outlives the moment (help text, a review finding, a commit message, a code comment):
  - Name the factor the claim depends on, then flip it — the trace that prompted a hypothesis is the worst test of it, because it is guaranteed to pass.
  - State what was observed, not the rule inferred from it, unless the bisection actually ran.
  - Verify a number before repeating it — a file length, a line reference, a count — rather than trusting an inherited figure.
  - Check the instrument before rewriting the code, when a check's result is surprising.
  - See `inquiry/20260715T1825Z-behavioral-claims-need-bisection.md` for the case that made this rule necessary.
- **Stop before changing this file or `.claude/settings.json`.** Propose changes and wait for approval; never apply them unilaterally.
- **Stop before anything goes outward.** A commit to a shared branch, a push, a published file — any output that leaves the workspace is a gate.

## Quality Properties

- **One job per function.** Each function does one identifiable thing and delegates the rest to well-named auxiliaries. Factor rather than accumulate.
- **Descriptive names throughout.** A name should tell the reader what the thing is for. No single-letter names outside genuinely conventional mathematical contexts.
- **Documentation kept true in the same edit.** When behavior changes, the purpose comment changes with it in the same commit. Never leave a comment describing how the code used to work.
- **Consistent with what is already there.** New code follows the patterns already in the project. Do not introduce a new style or naming convention without flagging it.
- **README current.** The top-level README says what the tool does, how the main parts fit, and how to run it.
- **Coherent commit history.** Commit in logical units, each with a clear message saying what changed and why.

### The Tree-Threading Logic Gets More Than the Minimum

`src/thread.clj` is the load-bearing, hardest-to-verify-by-behavior logic in the tool: mis-threaded conversations can produce output that reads as coherent prose while being subtly mis-sequenced, a plausible-but-wrong artifact that behavioral checks alone tend to miss. Its purpose comments are non-negotiable and must stay thorough enough to read cold — what the parent-map is, what the root sentinel means for each adapter, and how a multi-conversation file gets walked.

## Code Style

- **Shebang line required.** Every script opens with `#!/usr/bin/env bb` (Babashka) or the appropriate interpreter line so it can be invoked directly in a POSIX-compatible shell without explicitly naming the interpreter.
- **Idiomatic Clojure, not dogmatic Lisp.** Functional code that reads like what it means: threading macros (`->`, `->>`) and sequence operations where they clarify, not point-free contortions for their own sake.
- **Standard Babashka idioms.** Use `babashka.fs` for path operations, `cheshire` for JSON parsing, and the bundled library set — do not reach for dependencies that require a full Clojure project setup.
- **Expression-oriented by default.** Prefer `let` over mutation, `map`/`filter`/`reduce` over imperative loops, named auxiliaries over inline complexity.

A Clojure programmer reading this code should recognize it as ordinary, not as a translation of some other language's habits into parentheses.

## Environment

- **Developed on native Windows; also verified under WSL2 (Linux filesystem, not `/mnt/c/...`).** Confirmed 2026-07-17: dry-run and real conversion of Code session JSONL (including a session with subagent/tool-result side files) and Chat export ZIPs, collision refusal, `--skip-existing`, and output correctness all behave the same as on Windows. Babashka is a single native binary with first-class support on both platforms.
- **Install (Windows):** `scoop install babashka` (or the documented Windows installer). **Install (Linux/WSL2):** see the Babashka installer script or your distro's package if available. Verify with `bb --version` either way.
- **Shell:** the Bash tool in this harness runs Git Bash on Windows or the native shell under WSL2/Linux; shell invocations are POSIX `sh` either way. Babashka does not care which shell launched it.
- **Line endings and path separators:** use `babashka.fs` for all path construction. Rendered output is confirmed LF-only on both platforms (spot-checked under WSL2). Do not assume correctness on a platform this hasn't been run on — confirm behaviorally.

## Project Structure

See `docs/project-structure.md` for the full directory layout and conventions. `workflow/README.md` covers the working-document conventions (`workflow/plans/`, `workflow/reports/`) — loaded on demand, not carried in this file, since it's only relevant when work under `workflow/` is actually in progress.

## Reference Material

A new session should read this section before touching any task in an active plan under `workflow/plans/`. Do not read reference files speculatively — open them when the task requires it.

- **`reference/private/`** — real, personal fixtures needed to exercise the adapters and renderer against genuine data: a Chat export ZIP, raw Code session JSONL, and a rendered target-format transcript. Gitignored — never committed, never described here beyond category. See `reference/private/README.md` (also gitignored) for the current catalog of what's actually there and what each fixture is for.
- **`reference/README.md`** — catalog of all reference artifacts and their purpose. Read this first for orientation.

## Model and Effort Gate

Default for routine maintenance: **Sonnet, `high` effort.**

Escalate to **Opus, `high` effort** for any change to `src/thread.clj` (the tree-threading logic) — it's the one place a subtly wrong change produces plausible-but-wrong output rather than an obvious failure.

State the recommended model/effort explicitly when starting a task that touches that file, and stop if the active session doesn't match.
