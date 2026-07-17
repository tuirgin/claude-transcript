---
title: "Fix Plan — Switches Branch, Third Review"
date: 2026-07-15
status: complete
---


## Purpose

Address the ten findings in [20260715T2024Z-switches-recall-review-2.md](../reviews/20260715T2024Z-switches-recall-review-2.md), the third review of the `switches` branch. Finding 3 was resolved during the review itself as a documentation-only correction (see the review's own §3) and needs no batch here. Finding 9 was reviewed and declined — see "Not Actioned" below. Eight findings remain: 1, 2, 4, 5, 6, 7, 8, 10.

Four batches, ordered by severity and independence. Batch 1 is the real work and should land first regardless of what else happens; Batches 2 through 4 are cleanup and documentation accuracy that can be dropped without loss if the branch needs to land sooner.

## Gate Protocol

Stop after each batch. Present what was done and the behavioral check to run, and state the recommended model/effort for the next batch at that gate — per the standing gate discipline in `CLAUDE.md`. Do not roll into the next batch without release.

## The Probe Discipline for This Plan

**Read this before writing any check in any batch.** Batch 1 below fixes the sixth and seventh instances of the failure the project's bisection snapshot names: a docstring's claim about `babashka.cli`'s behavior, taken at face value and never itself probed. A second write-back, [20260715T2106Z-verbose-correct-output-defeats-the-gate.md](../snapshots/20260715T2106Z-verbose-correct-output-defeats-the-gate.md), records a related but distinct hazard surfaced while the review this plan follows was being written: a true, fully-verified claim that still produced an unintended source-code change, because the request to act on it was folded into a longer message instead of asked as its own question.

Two rules follow, and both apply here:

- **Name the axis a fix depends on and vary that axis, not the axis the last failure used.** Batch 1's fix is `:restrict true` and `:coerce {:date-format :string}`; the axis is *whether an unrecognized or uncoerced flag is silently accepted*, not flag position or leftover count, which is what the three prior guards on this branch were built to catch. A probe that only re-runs the existing stranded-flag table will pass without touching what actually broke.
- **If a batch turns up a further fix mid-work, stop and ask for it on its own**, in a message that does nothing else. Do not fold a new recommendation into a batch's completion report — the shape the operator asked for after the write-back above.

## Batch 1 — Close the two argument-parsing gaps

**Implementation notes.** Landed in `990df04`. `:restrict true` and `:coerce {:date-format :string}` added to `cli-spec` as specified; `cli-spec`'s docstring rewritten to state the `:restrict` precondition instead of the prior unconditional claim, and `report-cli-error`'s docstring extended to cover the unrecognized-flag case `:restrict` now routes to it. The full behavioral-check table below ran as specified, including the coercion-regression re-run and the stranded-flag control — no directory was created on any rejecting row, and `:restrict` did not newly reject any previously-working input. Model/effort used: Opus 4.8, `high`, as recommended.

---

Findings 1 and 2. Same file (`cli-spec`), same shape of defect: a flag that is not what the parser's contract assumes it is, silently mishandled instead of rejected.

### Finding 1 — an unrecognized flag is accepted and swallows the next token

`cli-spec` ([transcript_to_md.clj:517](../src/transcript_to_md.clj#L517)) has no `:restrict`. Add `:restrict true`. Verify it routes through the existing `report-cli-error` rather than introducing a new error path.

Also correct `cli-spec`'s own docstring ([transcript_to_md.clj:508-510](../src/transcript_to_md.clj#L508-L510)), which currently claims "babashka.cli returns anything that isn't a recognized flag in `:args`" — true only once `:restrict` is set. Update the claim in the same edit that makes it true, per `CLAUDE.md`'s "documentation kept true in the same edit."

### Finding 2 — `--date-format` with no value crashes instead of erroring cleanly

Add `:coerce {:date-format :string}` to `cli-spec`. This routes a valueless `--date-format` through `:error-fn` exactly like every other flag. Once this lands, `validate-date-format` can never receive a non-string, non-nil `date-format` again — its `catch IllegalArgumentException` clause was reached only via the boolean-`true` path this fix closes, so leave that catch in place for genuinely invalid *pattern strings* rather than widening it to also catch `ClassCastException`.

### Behavioral check — vary what actually broke, with controls

argv                                                     Expected
-------------------------------------------------------  --------------------------------------------------------------------
`--dry-runn --overwrite <in> <out>`                       `Unknown option: :dry-runn`; **nothing written**
`<in> <out> --date-format`                                clean `Invalid --date-format` message; no stack trace
`--dry-run --overwrite <in> <out>`                        unchanged: previews, nothing written (control)
`--date-format yyyy-MM-dd <in> <out>`                     unchanged: works (control)
`--flat <in> --dry-run` (single stranded flag)            still rejected by `reject-unparsed-args` — a different guard; confirm this batch did not touch it
`<in> <out> --tool-verbosity` (no value)                  unchanged: clean coerce-failure message (control on the sibling flag that already worked)

Confirm no directory is created by any of the rejecting rows. Re-run the CLI coercion table from the second fix plan's Batch 4 (`--truncate-lines abc`, `--truncate-lines 0`, `--tool-verbosity bogus`) to confirm `:restrict` did not newly reject anything that used to work.

**Recommended model/effort:** Opus 4.8, `high`. This is the third round of changes to `cli-spec`'s contract, and the lineage's own record is that confidence rises with each pass while the axis actually being tested narrows. Do not treat "the fix is one line" as license to skip the fuller table above.

## Batch 2 — Move the orphaned help-text line back to `OUTPUT`

**Implementation notes.** Landed in `e1839db`. The line moved exactly as specified — a cut-and-paste within the `print-usage` string literal, no logic touched. Behavioral check ran by reading full `--help` output: the line now sits as the last line of `OUTPUT`, immediately before the `TIMESTAMP FORMAT` heading, and `TIMESTAMP FORMAT` ends on the `--date-format` sentence. Model/effort used: Sonnet 5, `medium`, as recommended.

---

Finding 4. [transcript_to_md.clj:415](../src/transcript_to_md.clj#L415) — "Conversations with no message content are skipped, not written empty." belongs at the end of the `OUTPUT` section (where it sat on `main`), not at the end of `TIMESTAMP FORMAT`, where the new heading captured it without moving it.

### Behavioral check

`transcript-to-md --help` — read the full text once. Confirm the line appears as the last line of `OUTPUT`, immediately before the `TIMESTAMP FORMAT` heading, and that `TIMESTAMP FORMAT` now ends on the `--date-format` sentence instead.

**Recommended model/effort:** Sonnet 5, `medium`. A cut-and-paste within a string literal; no logic changes.

## Batch 3 — Collapse redundant parses and formatter construction

**Implementation notes.** Landed in `3a2b83b`. `validate-date-format` now returns the `DateTimeFormatter` it builds to probe the pattern (rather than the bare pattern string), threaded through `output-opts` as `:formatter`; `format-timestamp` takes that formatter directly instead of rebuilding one per conversation. A new `conversation-timestamp` function replaces the former `conversation-has-timestamp?`/`parseable-timestamp?` pair, returning the parsed `Instant` itself so `-main` parses each conversation's `:created-at` exactly once and threads the `Instant` through the skip-reporting pass, plan-building, and `conversation-output-path`. Batches landed in the order the plan specified (Batch 1 before Batch 3), so `validate-date-format`'s exception handling was touched once, not twice. Behavioral check ran as specified: the real Code session (`38dca7d1-…jsonl`) converted before and after at `--tool-verbosity full`, with and without `--date-format`, both diffs byte-identical. Additionally verified (beyond the plan's stated check, since I had restructured that exact path) that the skip-with-warning branch on a conversation with an unparseable `:created-at` still fires its original message. Model/effort used: Sonnet 5, `medium`, as recommended.

---

Findings 5 and 6. Both extend the previous fix plan's Batch 5 item on this file (parsing `:created-at` once and sharing the `Instant`) to the two places it did not reach.

- **Finding 5.** `format-timestamp` rebuilds a `DateTimeFormatter` from the user's `--date-format` pattern on every conversation. Have `validate-date-format` return the formatter it already builds (instead of returning the bare pattern string) and thread that formatter through, rather than rebuilding it downstream.
- **Finding 6.** `Instant/parse` runs up to three times per conversation: once in the skip-reporting `doseq`, again in the `filter conversation-has-timestamp?` pass, and again inside `conversation-output-path`. Parse once per conversation and carry the `Instant` (or have the guard predicate return it) rather than re-deriving it at each site.

Do this batch after Batch 1, not merely in parallel with it: Batch 1 makes it impossible for `validate-date-format` to ever receive a non-string, non-nil value, so its exception handling simplifies at the same time this batch is already touching the function's return shape. Doing the two in the other order means touching `validate-date-format`'s error handling twice.

### Behavioral check — pure refactor, so the check is byte-identical output

Convert the same real Code session (`references/claude-jsonl/38dca7d1-…jsonl`) before and after, at `--tool-verbosity full`, both with and without `--date-format`, and diff the two runs' output byte-for-byte. No behavioral difference is the correctness criterion here, exactly as the prior plan's equivalent item verified.

**Recommended model/effort:** Sonnet 5, `medium`. Mechanical once the sharing point is chosen; the check is a diff, not a design question.

## Batch 4 — Documentation accuracy, plus one cosmetic render fix

**Implementation notes.** Landed in `26ce923`. Finding 7: `:dry-run?` moved out of `output-opts` into its own local binding (`dry-run?`) in `-main`'s scope, matching the plan's preferred smaller change over documenting a fourth key `plan-conversation-write` ignores — its docstring already listed only the three keys it destructures, so no further docstring edit was needed once the map actually matched. Finding 8: `illegal-filename-chars-pattern`'s docstring rewritten to state the check runs unconditionally on every platform, with Windows named as the motivation for the character set rather than as a condition on when the check runs. Finding 10: `render-tool-use-entry` now emits its introducing `">"` only when `input-pairs` is non-empty. Behavioral check ran as specified: `render-tool-group` on the bare tool-use block, piped through `pandoc -f markdown -t plain`, confirmed the stray blank line is gone; the two-use `:off`/`:full` regression probes from the second fix plan's Batch 2 came back matching the expected separator shape, confirming this fix left `render-tool-group`'s own join separator untouched. Model/effort used: Sonnet 5, `medium`, as recommended.

---

Independent of each other and of everything above. Drop any of them without consequence.

- **Finding 7.** `plan-conversation-write`'s docstring lists three `output-opts` keys; `-main` hands it a fourth (`:dry-run?`) that this function never reads. Prefer keeping `:dry-run?` in `-main`'s own scope, since only `-main` consumes it, over documenting a fourth key the function ignores — the smaller change, and consistent with the function's own stated job ("where and whether to write").
- **Finding 8.** `illegal-filename-chars-pattern`'s docstring reads "Checked on Windows," implying a platform condition the code does not have — the check is unconditional. Correct the docstring to state that the check runs on every platform and that Windows motivates the character set, rather than adding a platform guard the project has no reason to want.
- **Finding 10.** `render-tool-use-entry` appends its introducing `">"` even when every input was filtered out, producing a stranded blank blockquote line before the `Tool Result` line. Emit the `">"` only when `input-pairs` is non-empty.

### Behavioral check

- Findings 7 and 8 are documentation-only; confirm by reading the corrected docstrings against what the code actually does — no running check needed, since nothing executable changes.
- Finding 10: `(render/render-tool-group [{:type :tool-use :name "Bare" :input {:a nil :b ""}}] nil)` piped through `pandoc -f markdown -t plain`, before and after — confirm the stray blank line inside the blockquote is gone and the `Tool:` / `Tool Result:` lines are otherwise unchanged. Re-run the two-use `:off` and `:full` probes from the second fix plan's Batch 2 as a regression guard on the separator logic this function shares.

**Recommended model/effort:** Sonnet 5, `medium`. Small and independent; Finding 10 is the only one needing pandoc rather than inspection.

## Not Actioned

**Finding 9** — a blank-line-after-YAML violation in `plans/completed/20260715T1825Z-switches.md`. Declined by the operator: the file is already committed and archived, and a whitespace-only recommit against a closed record buys nothing. No batch here; if that file is ever touched for a substantive reason, fold the fix in then.

**The previous review's Finding 10** (duplicate output paths within one run) remains open, per Batch 3 of the prior fix plan's decision to accept the filename-format migration rather than take the option that would have closed it as a side effect. Not in scope here; unchanged from before.

**A suspected `NullPointerException` in `slugify` on a nil conversation title**, named in the current review's "What I Did Not Report, and Why" section and explicitly withheld pending verification against real exports. Not a finding yet — investigate against `references/claude-exports/` before it becomes one.

## Sequencing

Batch 1 is independent and highest severity — land it first regardless of what else happens.

Batch 2 is independent of everything; a one-line move.

Batch 3 depends softly on Batch 1, per the note under Batch 3 above — do it second if both are happening.

Batch 4 is independent of everything and can land in any order, including before Batch 1.
