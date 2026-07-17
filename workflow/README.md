---
title: Workflow Conventions
date: 2026-07-17
status: active
---


## Purpose

This describes the conventions governing `workflow/` — plans, findings, reviews — kept out of `CLAUDE.md` deliberately, because it is only relevant when work under this directory is actually in progress. Read it before writing, moving, or closing anything in `workflow/plans/` or `workflow/reports/`.

## How This File Gets Read

The intended mechanism is a path-scoped `PreToolUse` hook — matching `Write`/`Edit` calls with `if: "Write(workflow/*)"` (and the `Edit` equivalent), reading this file, and returning its contents via `hookSpecificOutput.additionalContext`. **Not yet implemented.** A candidate `update-config` task.

Even once built, it has a real gap worth understanding rather than discovering by surprise:

- **It only fires for Claude Code's own `Write`/`Edit` tool calls.** Those carry an explicit `file_path` the hook can match against.
- **It does not fire for `Bash`.** A file under `workflow/` written or edited via a shell command — a heredoc, `sed`, `git` operations that touch tracked content, a subagent that reaches for `Bash` instead of `Edit` — has no reliably matchable path; the target is buried in an arbitrary command string. The hook silently does not run.
- **It does not fire for anything outside a Claude Code session at all.** Editing a file in `workflow/` directly in an editor, or from a separate terminal, has no hook to trigger — there is no session for a `PreToolUse` event to belong to.

What this means operationally: the hook, once built, is a convenience for the common case (Claude editing `workflow/` files directly), not a guarantee. It will not catch every path a change can take into this directory. Until it exists at all, and even after, the reliable rule is the same one it's meant to automate: **read this file at the start of any session — human or Claude — that is going to touch `workflow/plans/` or `workflow/reports/`, rather than assuming an automated mechanism has it covered.** The hook narrows how often that has to be a deliberate, remembered step; it does not eliminate the step.

## Directory Conventions

### workflow/plans/

- **`worklist.md`** — living document of work items not yet developed into a plan. Entries are individually ISO-datestamped. An item is removed once it has a plan; it does not persist alongside its own plan.
- **`proposals/`** — documents describing a direction under consideration but not yet decided, coarser-grained than a worklist item. Once a proposal's direction is decided, it graduates to `plan_{description}.md`; it does not stay in `proposals/` alongside its own plan.
- **`plan_{description}.md`** — an implementation or refactoring plan, ready for execution. Required contents:
  - Recommended model and effort level, with an inform-and-stop if the active session does not match.
  - Sections: Context and scope; Tasks (each with a verification strategy); Guards (explicit "do not" boundaries); Verification; Commit instructions, as needed.
  - Gating call-outs marking where the plan requires stopping for human review or intervention.
  - YAML header: title, date, `updated-at` (ISO 8601), status (`active`, `inactive`, `completed`).
  - Plans are living while active: mark tasks complete as they finish, add an implementation-notes subsection per task, record the short commit ID.
- **`completed/`** — plans no longer active, moved here and renamed `<iso-timestamp>_plan_{description}.md` on closure. Archived as written: an inaccuracy discovered later gets a status note appended, never a silent edit to the original record.

### workflow/reports/

- **`findings.md`** — living tracker of current, unaddressed findings. An entry moves to `closed/` once resolved, rejected, or otherwise settled; it does not linger in both places.
- **`reviews/`** — frozen code reviews, one file per review: `<iso-timestamp>_<description>.md`. Never updated after being written — a follow-up review is a new file.
- **`closed/`** — findings moved out of `findings.md` once settled: `<iso-timestamp>_<description>.md`. Frozen on arrival, same as `reviews/`.

## Cross-Cutting Conventions

- **Timestamp format:** archival filenames throughout `workflow/` (and `inquiry/`, at the project root) use the compact ISO 8601 basic form, `YYYYMMDDTHHmmZ` — for example, `20260715T1825Z`. Applied consistently so files sort correctly by filename alone.
- **Frozen-once-written:** applies to `workflow/plans/completed/`, `workflow/reports/reviews/`, `workflow/reports/closed/`, and `inquiry/` at the project root. All four share the same rule — write once, supersede with a new file, never edit the original — even though they hold different kinds of content.
- **Living vs. frozen is the operative distinction**, not the directory's subject matter. `worklist.md` and `findings.md` are living; everything else archival in this tree is frozen. Keep new categories honest about which side of that line they're on.
