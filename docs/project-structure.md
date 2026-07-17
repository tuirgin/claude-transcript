---
title: "Project Structure"
subtitle: "Directory layout and conventions for claude-transcript"
date: 2026-07-17
status: active
---


## Overview

This document is the map of the project's directory layout and the conventions governing each part of it. The tree below is a quick-reference; the prose under each heading is the actual specification.

## Directory Tree

```text
claude-transcript/
|-- CLAUDE.md                    # Project instructions, auto-loaded every session
|-- README.md                    # Public-facing essentials: what it is, how to use it
|-- bb.edn                       # Puts src/ on the Babashka classpath
|-- transcript-to-md             # POSIX launcher
|-- transcript-to-md.cmd         # Windows launcher
|-- docs/                        # Public-facing documentation not needed in session context
|-- inquiry/                     # Cross-project write-backs; frozen; scope exceeds this project
|-- reference/
|   |-- README.md
|   |-- claude-jsonl/            # Code-session JSONL fixtures safe to commit
|   |-- markdown/                # Target-format Pandoc Markdown examples, sanitized
|   `-- private/                 # Gitignored; contents never cited in public-facing docs
|-- src/                         # All source code
`-- workflow/
    |-- README.md                # Workflow conventions; loaded on demand, not by CLAUDE.md
    |-- plans/
    |   |-- completed/           # Closed plans, archived, never edited
    |   |-- plan_{description}.md
    |   |-- proposals/           # Undecided-direction documents, coarser than a worklist item
    |   `-- worklist.md          # Living backlog: work not yet planned
    `-- reports/
        |-- closed/               # Findings that have been resolved, rejected, or otherwise closed
        |-- findings.md           # Living tracker of current, unaddressed findings
        `-- reviews/              # Frozen code reviews, never updated
```

## Root-Level Files

### CLAUDE.md

Standing project instructions: what the project is, how to work on it, quality constraints, and the process gates that apply every session. Auto-loaded into context, so its cost is paid every turn — it is kept to what genuinely needs to be there every time.

### README.md

The public-facing entry point. States what the tool does and how to use it, at the level a first-time reader needs. Not the place for process detail or internal working notes.

### bb.edn, transcript-to-md, transcript-to-md.cmd

Root-level build and launcher files. `bb.edn` puts `src/` on the Babashka classpath so namespaces resolve from any working directory. `transcript-to-md` and `transcript-to-md.cmd` are the POSIX and Windows launcher scripts, pinning Babashka to `bb.edn` and the entry point.

## docs/

Public-facing documentation aimed at users and contributors, distinct from `README.md` in that it does not need to be loaded into every session's context. Holds this document and any future schemas, contracts, conventions, or longer-form human-facing reference material.

## inquiry/

Frozen, dated write-back artifacts produced when the project surfaces a finding relevant to the broader, cross-project testing-as-investigation inquiry — scope larger than this project itself.

- **Naming:** `<iso-timestamp>_<description>.md`, using the compact ISO 8601 (International Organization for Standardization date-time format) basic form `YYYYMMDDTHHmmZ`.
- **Discipline:** once written, never edited. A later finding supersedes with a new file, not a revision of the old one.
- **What makes a document belong here:** not its location, but an explicit, self-declared act of synthesis — the document states outright what it contributes to the inquiry and why. A file merely filed under `inquiry/` without that framing has not done the work the folder exists for.
- **Distinct from `workflow/reports/`:** reports are project-scoped findings about this codebase. Inquiry write-backs are scoped to the broader cross-project question and may need to be stripped entirely if this repository is later made public, independent of anything else in the tree. Kept as its own top-level directory, rather than nested under `workflow/`, so that removal stays a single, clean operation.

## reference/

Ground-truth input and output artifacts the project needs to verify itself against: sample inputs, target-format examples, and the oracle script.

- **`claude-jsonl/`** — Code-session JSONL fixtures safe to commit. `out-of-order.jsonl` is synthetic and exercises out-of-order threading.
- **`markdown/`** — target Pandoc Markdown output format, sanitized examples only. Currently empty; the real rendered reference is under `private/`.

### reference/private/

Gitignored subdirectory for reference material that is sensitive — personal data, credentials, anything that must never appear in a public-facing repository or be cited in public documentation. See `reference/private/README.md` (also gitignored) for the current catalog of what is actually there.

This split is coarse by design: everything under `private/` is excluded, full stop. Finer-grained needs — a curated, hand-verified excerpt that is safe to keep committed alongside sensitive siblings that are not — are implemented inside `reference/`'s own contents, not by inventing new top-level categories. `private/` is nested under its parent category rather than hoisted to a project-root `private/`, so that sensitive material stays adjacent to its public siblings; coverage is not lost by this — see "Private-material coverage" under Cross-Cutting Conventions below.

## src/

Root for all source code.

## workflow/

Root for the project's working documents: plans, findings, and the conventions governing them. Kept separate from `CLAUDE.md` deliberately — this material is only relevant when work under `workflow/` is actually in progress, and folding it into `CLAUDE.md` would make it session-context noise the rest of the time.

### workflow/README.md

Describes the project's workflow conventions and process gates in full — the material `CLAUDE.md` intentionally does not carry every session. Read it before writing, moving, or closing anything in `workflow/plans/` or `workflow/reports/`.

- **Loading mechanism:** a path-scoped `PreToolUse` hook, matching `Write`/`Edit` calls with `if: "Write(workflow/*)"` (and the `Edit` equivalent), that reads this file and returns its contents via `hookSpecificOutput.additionalContext`. Not yet implemented — a candidate `update-config` task. Even once built, it only fires for Claude Code's own `Write`/`Edit` tool calls with a matchable `file_path`; it does not fire for `Bash`-mediated edits or for anything outside a Claude Code session. Until it exists, and even after, the reliable rule is the one it is meant to automate: read `workflow/README.md` at the start of any session that is going to touch `workflow/plans/` or `workflow/reports/`.

### workflow/plans/

#### completed/

Plans that are no longer active — implemented, canceled, rejected, or otherwise closed. Moved here and renamed to `<iso-timestamp>_plan_{description}.md` on closure.

- **Archival discipline:** archived as written. A plan is a record of what was believed true when the work was directed. An inaccuracy discovered later gets a status note appended, never a silent edit to the original record.

#### plan_{description}.md

An implementation or refactoring plan, ready for execution. Required contents:

- Recommended model and effort level, with an inform-and-stop if the active session does not match.
- Sections: Context and scope; Tasks (the implementation steps, each with a verification strategy); Guards (explicit "do not" boundaries and scope limits); Verification; Commit instructions, as needed for special cases.
- Gating call-outs marking where the plan requires stopping for human review or intervention.
- YAML header: title, date, `updated-at` (ISO 8601), status (`active`, `inactive`, `completed`).

Plans are living documents while active: mark tasks complete as they finish, add an implementation-notes subsection per task, and record the short commit ID.

#### proposals/

Documents describing a direction under consideration but not yet decided — coarser-grained than a worklist item, and not yet at the stage of committed, step-by-step execution. Once a proposal's direction is decided, it graduates to `plan_{description}.md`; it does not stay in `proposals/` alongside its own plan.

#### worklist.md

Living document of work items that have not yet been developed into a plan. Entries are individually ISO-datestamped. An item is removed once it has a plan — it does not persist alongside its own plan.

### workflow/reports/

#### closed/

Findings moved out of `findings.md` once settled, one file per finding or closure batch: `<iso-timestamp>_<description>.md`. Frozen on arrival, same as `reviews/`.

#### findings.md

Living document of current, unaddressed findings — from code review, testing, or any other source. An entry moves to `closed/` once it is resolved, rejected, or otherwise settled; it does not linger in both places.

#### reviews/

Frozen code reviews, one file per review: `<iso-timestamp>_<description>.md`. Never updated after being written — a follow-up review is a new file, not a revision.

## Project-Specific Additions

- **`package.json` / `package-lock.json` / `node_modules/`:** editor tooling only (cSpell dictionaries), unrelated to the Babashka tool itself. Gitignored except the manifest files, which are committed for reproducibility.
- **`.clj-kondo/`, `.lsp/`:** editor and linter tooling caches, gitignored.

## Cross-Cutting Conventions

- **Frozen-once-written:** applies to `workflow/plans/completed/`, `workflow/reports/reviews/`, `workflow/reports/closed/`, and `inquiry/`. All four share the same rule — write once, supersede with a new file, never edit the original — even though they hold different kinds of content.
- **Living vs. frozen is the operative distinction**, not the directory's subject matter. `worklist.md` and `findings.md` are living; everything else archival in this tree is frozen. Keep new categories honest about which side of that line they are on.
- **Private-material coverage:** a repository-wide gitignore glob, `**/private/`, covers every `private/` directory anywhere in the tree, present or future — a single rule rather than a per-category entry that each new sensitive subcategory has to remember to add. This gives single-point-of-control over *exclusion* while leaving sensitive material nested next to its public siblings for locality. It does not give a reviewer a single directory to eyeball; that would require hoisting `private/` to the project root instead, at the cost of the locality this structure otherwise prioritizes.
- **Timestamp format:** archival filenames throughout `workflow/` and `inquiry/` use the compact ISO 8601 basic form, `YYYYMMDDTHHmmZ` (for example, `20260715T1825Z`). Applied consistently so files sort correctly by filename alone.
