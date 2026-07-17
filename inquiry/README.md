---
title: Inquiry — Background
date: 2026-07-17
status: active
---


## Purpose

This directory holds this project's write-backs to a broader, cross-project inquiry into testing-as-investigation — what it actually takes to verify software correctness when verification is constrained to behavior rather than reading source. This file is the grounding a reader needs to make sense of the write-backs below without reconstructing it from git history.

## The Don't-Read-the-Code Stance

This tool was built under a deliberate constraint: the operator directed and verified the build entirely by behavior — running the tool, checking output against references — without reading the generated Clojure in detail. The agent wrote the code; understanding-before-building was inverted on purpose, so that verification had to stand on its own rather than leaning on code review. The project was the exercise case for that stance, applied to a real, wanted build (a Babashka/Clojure CLI converting Claude conversation exports to Pandoc Markdown), across a build that ran 2026-06-20 through 2026-07-15.

## Current Status

The build is finished and the project has moved to ordinary utility maintenance — see `CLAUDE.md` for the standing conventions that now govern it. `inquiry/` stays open: if a future session surfaces something that bears on the broader testing-as-investigation question, it's worth writing up here. But that is no longer this project's focus or reason for existing.

## Write-Backs So Far

- **[20260620T0342Z — Dogfooding Don't-Read-the-Code on a Real Build](20260620T0342Z-dont-read-the-code-writeback.md).** Across Phase 1 of the build, a behavioral gate can be right in spirit and wrong in letter — three ways the gate can be too weak, passing when it should not.
- **[20260715T1825Z — A Behavioral Claim Needs Its Bisection, Not Just Its Trace](20260715T1825Z-behavioral-claims-need-bisection.md).** One parsing rule was described wrongly four times in a row by three different parties, each with a real, correctly-run trace attached. Running the code is not the safeguard; varying the input systematically is, and the stance doesn't supply that on its own.
- **[20260715T2106Z — A Correct, Fully-Verified Output Stream Can Still Defeat the Gate](20260715T2106Z-verbose-correct-output-defeats-the-gate.md).** A different failure mode: nothing reported was false or unverified, and the gate broke anyway — a true claim arrived carrying an authorization nobody meant to give.
