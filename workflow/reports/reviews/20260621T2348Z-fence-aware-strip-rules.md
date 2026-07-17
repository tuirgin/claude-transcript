---
title: Fence-Awareness for strip-rules-before-headings — Gate Review
date: 2026-06-21
---

## What Was Done

Introduced `fence-delimiter-pattern` and `map-lines-outside-fences` as a shared
fence-tracking helper in [render.clj](../src/render.clj). Two existing passes
were updated to use it:

- `strip-rules-before-headings` — rewritten from a naive `str/replace` regex to
  a stateful reduce via `map-lines-outside-fences`. A pending-rule / pending-blanks
  atom pair holds a candidate `---` line until the next non-blank outside-fence
  line is seen. If that line is a heading, the rule and blanks are discarded; if
  not, they are flushed before the current line. A sentinel non-heading line is
  appended before processing so a trailing `---` (with no following line) is
  emitted correctly.

- `shift-body-headings` — previously contained its own inline fence-tracking
  reduce. Now delegates to `map-lines-outside-fences`, removing ~20 lines of
  duplicated fence logic.

## Behavioral Checks Run

Four cases verified via `/tmp/fence-check.clj`:

1. `---` inside a fenced code block is preserved; outer `---` before a heading
   is stripped. **Pass.**
2. Trailing `---` with no following heading is preserved. **Pass.**
3. `---` directly before a heading is stripped. **Pass.**
4. Text with no rules passes through unchanged. **Pass.**

Full transcript run against `38dca7d1` and `b93daf28` JSONL files: both
produced output without error.

## Call

Fix is correct. The latent fence-blindness bug in `strip-rules-before-headings`
is closed. The shared helper eliminates the duplicated fence logic in
`shift-body-headings` as a byproduct.
