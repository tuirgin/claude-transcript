---
title: "Fix Plan — Switches Branch Recall Review"
date: 2026-07-15
status: complete
---


## Status — Complete

All five batches resolved 2026-07-15. Batches 1, 2, 4, and 5 landed in code; Batch 3 was an operator decision, and the decision reached departs from all four options as written below — see its note. Commits, in order: `bdcf3da` (Batch 1), `3227b13` (Batch 2, amended once for commit-attribution only), `6bcb436` (Batch 4), `e387787` (Batch 5).

Model/effort actually used departed from the plan's per-batch recommendations in one respect: Batches 1 through 5 all ran on Sonnet 5 or Opus 4.8 rather than the Sonnet 4.6 named in Batches 2, 4, and 5 — Sonnet 4.6 had already been superseded by the time the work happened, and Sonnet 5 was treated as its current equivalent throughout. Batch 1 ran on Opus 4.8 as the plan recommended.

## Purpose

Address the fifteen findings in [20260715T1904Z-switches-recall-review.md](../reviews/20260715T1904Z-switches-recall-review.md), which reviewed the post-fix `switches` branch (`git diff main...HEAD`) for recall.

Five batches, ordered by severity and independence. Batches 1 through 3 are the real work; 4 and 5 are cleanup that can be dropped without loss if the branch needs to land sooner.

One finding — Batch 3, the filename-format migration — is a **decision, not a fix**, and is written to be answered rather than implemented.

## Gate Protocol

Stop after each batch. Present what was done and the behavioral check to run, and state the recommended model/effort for the next batch at that gate — per the standing gate discipline in `CLAUDE.md`. Do not roll into the next batch without release.

## The Probe Discipline for This Plan

**Read this before writing any check in any batch.** This plan's Batch 1 exists because the previous plan's Batch 3 shipped a guard with an unvaried axis, which was itself the fifth instance of that failure on the same parser rule. This plan is a likely place for the sixth.

The rule from `CLAUDE.md`, applied concretely here:

- **Derive the probe set from what the current claim depends on**, not from what the last failure used. Batch 3 of the prior plan varied flag type, because flag type is what Pass 4 got wrong. Its own guard depended on leftover count, which it never varied. Inheriting a check set is not varying.
- **Every batch below names the axis its fix rests on.** Vary that one first, and include the control that constrains the fix — a probe that must keep *passing* is as load-bearing as one that must start failing.
- **Do not mark a batch complete from its commit message.** Re-run the checks. The previous plan noted this and was itself an instance of getting it wrong.

## Batch 1 — Reject a flag-shaped `<out-dir>` — COMPLETE

Landed in `bdcf3da`, implemented as specified: `flag-shaped?` lifted from the two inline tests, shape checked at the `<out-dir>` position, count checked beyond it, docstring rewritten to describe the two-rule guard. The full probe table ran against the built tool rather than being reasoned about: all four rejection cases produced the named error with nothing written, and all four controls (`realout`, bare default, `--dry-run` alone, `-h`) still worked. Re-verified in a clean scratch directory per run, since an earlier collision from a prior probe's output briefly masked the `in.jsonl --dry-run` control's real exit code.

Finding #1. The highest-severity item on the branch: `--flat <input> --dry-run` performs a real write into a directory named `--dry-run`.

### The defect — a count rule at a shape problem

`reject-unparsed-args` ([transcript_to_md.clj:551](../src/transcript_to_md.clj#L551)) guards on `(seq (rest after-input))`, which fires only at two or more leftovers. A single stranded flag passes through and is bound as `<out-dir>` at [transcript_to_md.clj:570](../src/transcript_to_md.clj#L570).

The slice is right — `after-input` is everything past `<input>`, which is what the previous review's "Correction to the Correction" established. The **predicate** is what is one position too late.

### Why the prior fix did not reach it

The implementation is faithful to what Batch 3 of [the prior plan](completed/20260715T1825Z-switches-review-fixes.md) directed. That plan settled the contract as a count rule — "anything past the second positional is an error" — and explicitly declined to branch on token shape. The rule is complete for positions three and beyond and silent about position two.

**This batch amends that settled contract.** At the `<out-dir>` position, shape is the only signal that distinguishes a legitimate directory from a swallowed flag, so a count-only rule cannot close the hole. Do not read the prior plan's "Do not branch on whether the leftover starts with `-`" as governing here; it was scoped to positions three and beyond, where it remains correct.

### The change — check shape at position two

- Reject a single leftover that is flag-shaped, while continuing to accept a single bare leftover as `<out-dir>`. Positions three and beyond keep the existing count rule unchanged.
- Reuse the existing flag-shaped test rather than introducing a second spelling of it. `reject-unparsed-args` already computes `#(str/starts-with? % "-")` twice inline ([transcript_to_md.clj:552](../src/transcript_to_md.clj#L552) and [:554](../src/transcript_to_md.clj#L554)); lift it to a named predicate and use it in all three places. Per `CLAUDE.md`: descriptive names, composable helpers.
- Keep the message style of the existing guards — name the offending flag, then point at the grouping fix.
- Update the docstring in the same edit. It currently describes the guard it *should* be; make it describe the guard it *is*, including why position two is checked by shape and positions three and beyond by count.

### The `--` case is already settled — do not relitigate it

A `--`-escaped literal is indistinguishable from a swallowed flag at position two. Verified rather than inherited:

```clojure
(cli/parse-args ["in.zip" "--" "--flat"] spec)
;; => {:args ["in.zip" "--flat"], :opts {}}
```

So this batch makes an out-dir deliberately named `--flat` unreachable. The prior plan already accepted exactly this tradeoff — "escaping a flag only to have it dropped is the same silent failure, so both are rejected" — so extending the shape check to position two is consistent with the decision already made, not a reversal of it. No new decision is needed.

### Behavioral check — vary leftover count

**The axis this fix rests on is leftover count.** Vary it, and hold flag type varied too so the closed axis stays closed:

argv                                Expected
---------------------------------   ----------------------------------------------------------
`--flat <in> --dry-run`             error naming `--dry-run`; **nothing written**
`--flat <in> --date-format`         error naming `--date-format`; nothing written
`--flat <in> --dry-run out`         error, still (regression guard on the closed axis)
`--flat <in> --date-format P out`   error, still (regression guard on the closed axis)
`--flat <in> realout`               **writes to `realout/`** — the control; must keep working
`<in>`                              writes to `output/` — bare default, must keep working
`<in> --dry-run`                    previews; must keep working (no leading flag, parses normally)
`<in> out extra`                    error; third-positional rule unchanged

Confirm no `--dry-run` or `--overwrite` directory is created by any run in the table. `-h` still prints usage and exits 0.

**Recommended model/effort:** Opus 4.8, `high`. This changes `-main`'s argument contract and amends a contract a prior plan marked settled. It is also the sixth pass on a rule that has drawn four confident wrong claims; the probe table above is the deliverable as much as the code is.

## Batch 2 — Close the blockquote separator gap in tool rendering — COMPLETE

Landed in `3227b13`. Took the plan's suggested shape: `(interpose [">"] per-use-lines)` at the join rather than a separator appended inside each branch. Finding #9 (Batch 5's `false`-input drop) was folded in here as the plan proposed, since it is the same file and the same function family. Verified with `pandoc -f markdown -t plain` at all three tiers with two synthetic uses (each `Tool:`/`Tool Result:` line on its own paragraph) and one (the control — no stray separator); a synthetic input map with `false`, `0`, `""`, and `nil` rendered exactly the `false` and `0` entries. The literal "re-run the diff gate against the Python oracle" instruction was not followed as written: tool-block content is excluded from both sides of that oracle's structure/threading/prose comparison by design (see `project_oracle_scope` in memory), so it would not have been sensitive to this change. Instead, both real Code sessions were run end-to-end at the default `:full` tier and their output confirmed to parse cleanly through pandoc with no warnings — a broader regression guard, though neither real fixture happened to contain a genuine multi-tool-use message, so the multi-use claim itself rests on the synthetic probe.

Findings #2 and #3. One root cause, two tiers affected — and the default tier is one of them.

### The defect — a missing separator in two tiers

`render-tool-group` ([render.clj:186-193](../src/render.clj#L186-L193)) joins per-use line groups with no separator between uses. Two adjacent `>` lines are a single Markdown paragraph, so they render run-on:

- At `:off`, every consecutive pair of tool names merges: `Tool: Read Tool: Grep` on one line. The tier exists to be a legible audit trail.
- At `:full` (**the default**), each use's `Tool Result` line merges into the next use's `Tool` line. Pre-existing, and it affects every multi-tool message the tool has ever emitted.

Fix both together; fixing `:off` alone leaves the default path wrong.

### The change — separate at the join

- Insert the `[">"]` separator between uses in the `mapcat`, and in the `off?` branch between tool-name lines.
- Consider whether the separator belongs at the join rather than inside each branch — `(interpose [">"] per-use-groups)` expresses "uses are separated" once, instead of each branch remembering to append. Prefer the shape that makes the next tier added structurally unable to forget it. `CLAUDE.md`: one job per function, factor rather than accumulate.

### Behavioral check — pandoc is the oracle

**Use pandoc, not your eyes.** This is the finding that exists because emitted text reads as correct in a terminal and only the renderer disagrees. Piping through `pandoc -t plain` is the oracle; reading the Markdown is not.

- `render-tool-group` with **two** uses at `:off` → `pandoc -f markdown -t plain` shows `Tool: Read` and `Tool: Grep` on **separate lines**.
- Same at `:full` → each `Tool:` and `Tool Result:` on its own line, and use-to-use boundaries not merged.
- Same at `:truncated`.
- **One** use at each tier — the control. A single-use group has no separator to insert and must not gain a stray trailing `>`.
- Re-run the diff gate against the Python oracle. `:full` is the default and the oracle covers structure; a separator change to the default path is exactly what that gate is for.

**Recommended model/effort:** Sonnet 4.6, `high`. Small, well-specified change — but the check is pandoc, not inspection.

## Batch 3 — Decide the filename-format migration (operator decision, not a fix) — DECIDED

Decided 2026-07-15: **accept it, without documenting the change** — a fifth option outside the four below. The tool has no public release and no user besides its operator yet; there is no archive-holding third party for the documentation in option 1 to serve, and the operator's own stated preference is that README and help text describe current behavior rather than migration history. No code changed and no documentation was added. Revisit this decision before any public release, since option 1's rationale (an archive the tool does not own) will start to apply once other people's transcript trees exist.

Finding #6. **This batch is a question. Do not implement it without an answer.**

The new default timestamp (`YYYY-MM-DD-HHMMSSZ`) computes a different path than the old (`YYYY-MM-DD`), so every transcript converted before this branch is invisible to the collision detection shipped beside it. Re-running against an existing archive silently produces a duplicate rather than a collision — against a tool that promises it never silently overwrites or skips. It does neither; it duplicates, which the collision vocabulary has no word for.

Verified: `references/markdown/2026-06-20_rediscovering-currying-in-ocaml_20bbd553.md` is in the old shape, and a re-run beside an old-format file yields two files for one conversation.

This is a judgment call about an archive the tool does not own, so the options go to the operator rather than being resolved here:

1. **Accept it.** Document that the format changed, and that a one-time re-run against an existing tree produces duplicates the user resolves by hand. Cheapest; pushes the cost onto the person with the archive.
2. **Detect the old shape.** When planning a write, also probe for the pre-branch filename (`<YYYY-MM-DD>_<slug>_<uuid>.md`) and treat a hit as a collision. Preserves the never-silently-duplicate guarantee, at the cost of a legacy-format concern living in `conversation-output-path` forever. Weigh against `CLAUDE.md`'s altitude preference: a special case layered on shared infrastructure is a signal the fix is at the wrong depth.
3. **Match on the stable part.** The `_<slug>_<short-uuid>.md` suffix is unchanged across formats and the short-uuid is the identity component. Glob the target directory for `*_<slug>_<uuid>.md` and collide on any match, regardless of timestamp shape. Generalizes instead of special-casing, and would also catch a collision after a `--date-format` change. Costs a directory read per conversation.
4. **Provide a migration path.** A `--rename-legacy` mode, or a note pointing at the shell one-liner. Most work; only worth it if the archive is large.

**My recommendation is option 3**, on altitude grounds: it treats "same conversation, different timestamp rendering" as the general case, which is what a user-facing `--date-format` makes it. Option 1 is defensible if the archive is small enough to fix by hand once.

Note that option 3 also closes Finding #10 (undetected duplicate paths *within* one run) as a side effect, since both want identity keyed on something other than the full computed path.

**Behavioral check:** whichever option is chosen, the check is a populated old-format tree plus a re-run, confirming the promise in the help text matches what happens. If option 1, the check is that the documentation says so.

**Recommended model/effort:** Opus 4.8, `high` — if it becomes code. The decision itself needs the operator, not a model.

## Batch 4 — Validate what the tool claims to validate — COMPLETE

Landed in `6bcb436`, all three items as specified. `validate-date-format` now checks the formatted sample against a Windows-illegal-character-plus-control-character pattern, closing #4 and #5 with the one check the plan argued for. `conversation-has-timestamp?` was widened to `parseable-timestamp?` via a new helper, and the skip warning now distinguishes a malformed timestamp from a missing one. `cli-spec` gained `:error-fn report-cli-error`. All checks in the plan's table were run against the built tool: both date-format rejections (no stack trace, no directory created) and their controls; a three-conversation Chat fixture (one malformed `created_at`, one `null`, two well-formed) converting the two well-formed conversations with distinct accurate warnings and exit 0; all four CLI coercion-error cases (`--truncate-lines abc`, `--truncate-lines 0`, `--tool-verbosity bogus`, valueless `--tool-verbosity`) plus their valid-value controls.

Findings #4, #5, #7, #8. Four places where a guard exists but does not cover the case that reaches the user.

- **`--date-format` producing an illegal filename** ([transcript_to_md.clj:480](../src/transcript_to_md.clj#L480)). `validate-date-format` checks that the pattern compiles and formats non-empty; it never checks the rendered segment. `--date-format "yyyy-MM-dd HH:mm"` crashes with a raw `InvalidPathException` on Windows — the project's stated primary platform — and `HH:mm` is the obvious way to write a time. Validate the *formatted sample* for path separators and characters illegal in a filename, and reject with the same clear-message style as the sibling guards. This also closes Finding #5, where `--date-format "yyyy/MM/dd"` silently defeats `--flat` by smuggling separators into the filename. One check, both findings — which is the argument for doing it at the sample-formatting step rather than at either call site.
- **Unparseable `created-at`** ([transcript_to_md.clj:132](../src/transcript_to_md.clj#L132)). `conversation-has-timestamp?` tests `(some? …)` but the code now needs *parseability*, since `Instant/parse` replaced `subs`. A conversation with a present-but-malformed timestamp aborts the whole run with a raw stack trace, taking every well-formed conversation with it. Widen the predicate to "has a parseable timestamp" so such a record takes the existing skip-with-warning path instead. Keep the warning text honest about which of the two reasons applied.
- **Parser-level coerce failures** ([transcript_to_md.clj:456](../src/transcript_to_md.clj#L456)). `--truncate-lines abc` and a valueless `--tool-verbosity` die inside `babashka.cli` with a raw `ExceptionInfo` before the tool's own careful validation runs. Add `:error-fn` to `cli-spec`, or wrap `parse-args`, so every argument error reports in one voice. The tool is currently careful wherever it owns the check and raw wherever the library does.

### Behavioral check — probe the gap, not the guard

Each item's axis is "the guard's stated purpose versus the case that reaches the user," so probe the gap, not the guard:

- `--date-format "yyyy-MM-dd HH:mm"` → clear error, no stack trace. `--date-format "yyyy/MM/dd" --flat` → clear error, **no nested tree created**. Control: `--date-format yyyy-MM-dd_HH-mm` still works, and the default (no flag) still works.
- A fixture with `:created-at "2026-06-15 23:11:34"` → that conversation is skipped with a warning and **the rest of the export still converts**. Control: well-formed timestamps unaffected; a nil timestamp still takes its existing path.
- `--truncate-lines abc`, `--truncate-lines 0`, `--tool-verbosity bogus`, `--tool-verbosity` with no value → four clear errors in the same voice, no stack traces. Control: valid values of each still work.

**Recommended model/effort:** Sonnet 4.6, `high`. Mechanical once specified, but the date-format validation needs its rejection set probed on Windows rather than reasoned about.

## Batch 5 — Cleanup — COMPLETE (partially landed earlier, undocumented)

Finding #9 was folded into and fixed by Batch 2 (`3227b13`), as this plan's own text suggested, but that fact was not recorded until this note. Finding #13 turned out to already be resolved as a side effect of Batch 1's docstring rewrite — the opening sentence it complained about no longer exists in that form, so nothing further was needed. The remaining four items — #11, #12, #14, #15 — landed in `e387787`, as specified: an `:error` branch added to `execute-planned-write`'s `case`; `Instant/parse` run once in `conversation-output-path` with the default/year/month formatters `def`'d at namespace level (verified byte-for-byte identical output on both real Code sessions before and after); `truncate-value-lines`' docstring corrected to describe the actual (uninverted) indentation contract; and `default-truncate-lines` moved into `render.clj` (with `transcript_to_md.clj` now referencing `render/default-truncate-lines` rather than duplicating the constant, slightly beyond the plan's literal "def the... formatters" wording but consistent with its "prefer defaulting inside render.clj" instruction) so a library caller passing `:tool-verbosity :truncated` alone still truncates — confirmed with a 39-line synthetic probe truncating at the default of 20.

Findings #9, #11, #12, #13, #14, #15. Independent of each other and of everything above; drop any of them without consequence.

- **`false` tool inputs dropped** ([render.clj:150](../src/render.clj#L150)). `(and v (not= v ""))` treats `false` as absent, so `AskUserQuestion`'s `multiSelect: false` and `Edit`'s `replace_all: false` vanish from the audit trail. Use `(and (some? v) (not= v ""))`. The docstring already claims the correct behavior ("nil or blank"), so only the code moves. *Check:* an input map with `false`, `0`, `""`, and `nil` renders exactly the first two. This one is closest to a real bug — promote it to Batch 2 if that batch is open anyway, since it is the same file and the same function family.
- **`case` with no default** ([transcript_to_md.clj:252](../src/transcript_to_md.clj#L252)). Add an `:error` branch that throws with a named message, moving the invariant out of the comment and into the code.
- **Redundant parse and formatter construction** ([transcript_to_md.clj:137-144](../src/transcript_to_md.clj#L137-L144)). Parse the Instant once in `conversation-output-path` and pass it to both helpers; `def` the default, year, and month formatters at namespace level. *Check:* output is byte-identical before and after — this is a pure refactor, so the diff gate is the check.
- **Three docstring corrections.** `reject-unparsed-args`' opening sentence ([:532](../src/transcript_to_md.clj#L532)) does not survive being quoted alone and will be quoted alone by the next person debugging Finding #1 — fold the precondition into it. `truncate-value-lines` ([render.clj:85](../src/render.clj#L85)) describes an indentation contract its only caller inverts. `render-conversation`'s render-opts list does not mark `:truncate-lines` as required under `:truncated`, which silently no-ops the tier for a library caller ([render.clj:148](../src/render.clj#L148)) — prefer defaulting inside `render.clj` so the two keys are independent, which fixes the doc by making it true.

**Recommended model/effort:** Sonnet 4.6, `medium`. Localized, and each item has a stated expected output.

## Sequencing

Batch 1 is independent and highest severity — land it first regardless of what else happens.

Batch 2 is independent of Batch 1 and touches only `render.clj`.

Batch 3 gates on an operator decision and may become no code at all. It is not blocked by anything, but option 3 would subsume Finding #10, so **decide Batch 3 before writing any intra-run duplicate check**, or the work is done twice.

Batch 4 is independent. Its date-format item touches `validate-date-format`, which Batch 3's option 2 or 3 would also touch — do Batch 4 first if both are happening, since it is the smaller and better-specified of the two.

Batch 5 is independent of everything. Its `false`-input item is worth folding into Batch 2.

## Cross-Pollination

Three notes for the write-back, recorded in full in the review:

1. **Pass 5 exists, and the fix carried the defect forward.** Batch 3 of the prior plan varied flag *type* — the axis Pass 4 burned on — and closed it. It never varied leftover *count*, the axis its own guard rested on. The check set was inherited from the previous failure rather than derived from the current claim. Awareness did not prevent it; the plan named the hazard in its own text and shipped it anyway. **Vary the axis your claim rests on, which is rarely the axis that burned you last time.**

2. **A settled contract can be complete and still have a hole.** The prior Batch 3's count rule is correct for positions three and beyond and silent about position two. Not a coding error, not a review miss, not an unvaried probe — a specification narrower than its problem, written in the confident voice of a settled decision. For the don't-read-the-code stance this is a distinct hazard: the artifacts that *direct* the work carry the same overgeneralization risk as claims about the code, and a decision marked **settled** is the least likely thing to be re-probed. The bisection discipline needs to point at the plan, not only at the code.

3. **The rendering layer's missing oracle has now shipped a real defect.** [20260622T0329Z-rendering-layer-has-no-oracle.md](../reviews/20260622T0329Z-rendering-layer-has-no-oracle.md) recorded the gap as a known risk. Finding #2 is that risk cashing out: `--tool-verbosity off` emits text that reads as correct and renders as one run-on line, and eyeball verification structurally cannot see the difference because eyeballs read source text, not rendered output. `pandoc -t plain` on one representative block is a ten-second oracle for the whole class. Worth proposing as a standing check for any change to `render.clj`, not a one-off for this batch.
