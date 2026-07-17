---
title: Findings — Low Priority
date: 2026-07-15
status: active
---

## Purpose

A running list of findings judged low-priority enough to leave unfixed, so they stay findable instead of getting lost between review passes. Not a plan — no steps, no owner, no target date. When one gets fixed or is decided against fixing, move its line here to a strikethrough or delete it; do not let this file accumulate stale entries silently.

## Open

- **`--truncate-lines 0` refuses a run under `--tool-verbosity off`/`full`, where the value is never read.** The validation in `resolve-render-opts` runs unconditionally instead of only under `:truncated`, so a value that would have no effect still aborts the run. Refusal only, not data loss. Detail: `workflow/reports/reviews/20260715T2344Z-switches-recall-review-3.md`, Finding 1.

- **`resolve-render-opts` always populates `:truncate-lines`, duplicating the default `render.clj` already applies.** `render-tool-use-entry` already falls back to `default-truncate-lines` when the key is nil; the CLI layer applying the same default again means two places can drift. Detail: `workflow/reports/reviews/20260715T2344Z-switches-recall-review-3.md`, Finding 2.

- **`conversation-timestamp` throws `ClassCastException` on a non-string `:created-at` instead of returning nil.** Contradicts its own docstring contract. Marked PLAUSIBLE rather than confirmed — every `created_at` in the real 07-day export is a string, so this is unreachable from current fixtures. Detail: `workflow/reports/reviews/20260715T2344Z-switches-recall-review-3.md`, Finding 3.

- **`render/date-portion` derives the YAML `date:` field by string-slicing `:created-at`, independently of the `Instant` the CLI layer now parses for the same conversation.** They agree for every timestamp the adapters currently emit (all `Z`-suffixed), but would diverge for a non-`Z` offset. Marked PLAUSIBLE — no adapter emits a non-`Z` offset today. Detail: `workflow/reports/reviews/20260715T2344Z-switches-recall-review-3.md`, Finding 4.

- **Duplicate output paths within one run are not detected.** Two conversations that resolve to the same computed path both plan `:write`; the second silently overwrites the first, even under the default policy whose documented promise is that it never does. Open by decision, not oversight: `--date-format yyyy-MM-dd` was the realistic way to trigger this and the filename-format migration decision (see below) removed the reason anyone would run it. Detail: `workflow/reports/reviews/20260715T1904Z-switches-recall-review.md`, Finding 10; reaffirmed in `workflow/reports/reviews/20260715T2344Z-switches-recall-review-3.md`, "What I Did Not Report."

## Decided, Not Issues

- **The default filename timestamp changed shape** (`<YYYY-MM-DD>_` → `<YYYY-MM-DD-HHmmssZ>_`), which means the branch's collision refusal does not protect a tree written by the earlier tool version. This was raised, decided, and re-confirmed — not left open. See `workflow/plans/completed/20260715T1957Z-switches-recall-review-fixes.md`, Batch 3, and `workflow/reports/reviews/20260715T2344Z-switches-recall-review-3.md`, "What I Did Not Report." Do not re-raise.
