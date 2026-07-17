---
title: "Fix Plan — Switches Branch Code Review"
date: 2026-07-15
status: complete
---


## Status — Complete, and Wrong in One Place

All three batches landed and were verified. Archived 2026-07-15.

**Batch 3's description of the defect below is inaccurate and is preserved unedited.** It states that `-main` discards leftover tokens past the first two positionals; in fact it binds the swallowed flag *as* `<out-dir>`, which is why the implemented guard inspects everything past `<input>` rather than past `<out-dir>` as this plan specifies. The corrected mechanism is in the review's "Correction to the Correction"; the lesson is in `snapshots/20260715T1825Z-behavioral-claims-need-bisection.md`.

The wrong text stays because this plan is a record of what was believed when the work was directed, and that belief is the subject of the write-back. Read it as history, not instruction.

## Purpose

Address the five CONFIRMED findings in [20260715T1745Z-switches-code-review.md](../../reviews/20260715T1745Z-switches-code-review.md), which reviewed the `switches` branch (`git diff main...HEAD`).

Batches 1 and 2 are **complete and verified** (commits `e26e9a5`, `10e95f1`). Batch 3 remains, and was **rewritten on 2026-07-15** after a follow-up bisection overturned the finding it was built on. See "Why Batch 3 Changed" below — the batch is no longer documentation-only.

## Gate Protocol

Stop after each batch. Present what was done and the behavioral check to run, and state the recommended model/effort for the next batch at that gate — per the standing gate discipline in `CLAUDE.md`. Do not roll into the next batch without release.

## Batch 1 — Collect collisions across the pass instead of exiting on the first — COMPLETE

Findings #1 and #2. Landed in `e26e9a5`.

Re-verified 2026-07-15 against the 07-day ZIP: a `--dry-run` against a fully populated tree reports all 12 conversations (`would FAIL (exists) …` per path) followed by one summary line — `12 output path(s) already exist. Use --overwrite to replace them or --skip-existing to leave them alone.` — and writes nothing. The first-collision abort is gone.

## Batch 2 — Validate `--truncate-lines` and reject an empty `--date-format` — COMPLETE

Findings #4 and #5. Landed in `10e95f1`.

Re-verified 2026-07-15: `--truncate-lines -3` exits with `Invalid --truncate-lines: -3. Expected a positive integer.`; `--date-format ""` exits with `Invalid --date-format pattern: formats to an empty string.` The empty-format guard took the broader "formats to nothing" form rather than a blank-string check, as the batch left open.

## Why Batch 3 Changed

The original Batch 3 was documentation-only. It read: the restriction "does not exist," so drop the caveat from `usage-text` and `README.md`.

That premise was wrong. The review had run two probes — `["in.zip" "--flat" "out"]` and `["in.zip" "--date-format" "yyyy" "out"]` — both of which happened to omit a leading flag, and generalized from them. A bisection (recorded in the review's "Correction to Finding 3") isolated the actual rule:

> `babashka.cli/parse-args` scans flags until the first non-flag token. That token switches it into positional mode **permanently** — every later token lands in `:args` verbatim, flags included. It never switches back. When no flag leads, it begins in positional mode, collects the leading positionals, and flag-scanning resumes and then continues.

So a real restriction exists, and it is narrower than documented: **a flag before the first positional, plus another flag after it, with a positional in between.** The interior flag is silently swallowed. It is not about flag type — a boolean interior flag fails identically.

This matters because the failure is silent rather than cosmetic. In `-main` ([transcript_to_md.clj:529-530](../../src/transcript_to_md.clj#L529-L530)), `cli/parse-args` returns the swallowed flag in `:args`, and the next line destructures only `[path out-dir]` — everything beyond the first two positionals is discarded without inspection. So `transcript-to-md --flat in.jsonl --date-format yyyy out` honors `--flat`, silently ignores `--date-format`, writes default-formatted filenames, and exits 0.

The batch below therefore has a code half and a doc half. The code half is the real fix; the doc half is what remains once the code cannot silently swallow a flag.

## Batch 3 — Reject swallowed flags, then correct the caveat

Finding #3, as revised.

### Code — make the silent failure loud

- `-main` ([transcript_to_md.clj:528-533](../../src/transcript_to_md.clj#L528-L533)) destructures `[path out-dir]` from `:args` and discards the remainder. Any leftover token that begins with `-` is a flag the parser could not reach — reject it rather than ignoring it.
- Exit with a clear message naming the offending token and pointing at the fix (group flags before the positionals, or move them after both). Match the error style of the guards Batch 2 added — `resolve-render-opts` ([transcript_to_md.clj:507](../../src/transcript_to_md.clj#L507)) and `validate-date-format` ([transcript_to_md.clj:467](../../src/transcript_to_md.clj#L467)) are the pattern to follow.
- **Settled 2026-07-15: reject every leftover token, not just flag-shaped ones.** A stray third positional is discarded as silently as a swallowed flag today. The tool takes exactly two positionals; there is no invocation where a third is meaningful, so it is a user error worth naming. Be explicit rather than silently dropping.
- Do not branch on whether the leftover starts with `-`. Verified: `babashka.cli` consumes a `--` separator itself rather than passing it through, so `["in.zip" "out" "--" "--flat"]` yields `:args ["in.zip" "out" "--flat"]` — a *deliberately escaped literal*, indistinguishable in `:args` from a flag the parser swallowed. Both should be rejected anyway (escaping a flag past `--` only to have it dropped is the same silent failure), so the guard needs no such distinction. One rule: anything past the second positional is an error.
- Tailor the message to the token's shape even though the rule does not branch on it — a leftover that looks like a flag should say so and point at the grouping fix; a bare leftover should name it as an unexpected third argument. Same exit, clearer diagnosis.
- This makes the parser's mode-switch behavior a diagnosable error instead of a wrong-output-and-exit-0. Once it lands, the documented caveat is a convenience, not a load-bearing warning.

### Documentation — replace, do not merely delete

- `usage-text` ([transcript_to_md.clj:305-308](../../src/transcript_to_md.clj#L305-L308)) and `README.md` ([README.md:105](../../README.md#L105)) both claim "a flag wedged between two positionals does not [parse]." That is false as written: with no leading flag, exactly that shape parses correctly.
- The advice itself ("group flags before or after the positionals") is sound and should stay. Only the stated reason is wrong. Replace the justification with the real rule rather than deleting the guidance.
- Keep it short. The user-facing contract is "flags may lead or trail; do not split them across a positional" — the mode-switch mechanism belongs in the code comment, not the help text.
- Re-check the surrounding USAGE prose for any other claim that inherited the same assumption.

**Behavioral check:** confirm `transcript-to-md --flat <input> --date-format yyyy <out-dir>` now exits with a clear error naming `--date-format`, instead of writing default-formatted filenames and exiting 0. Confirm a stray third positional (`<input> <out-dir> extra`) also exits with a clear error rather than being discarded. Confirm both bookend forms still work end-to-end — all flags leading, and all flags trailing — and that the interior-flag-with-no-leader form (`<input> --date-format yyyy <out-dir>`) still parses, since it does today and the fix must not break it. Then confirm the amended help text matches what those runs actually do. `-h` still prints usage and exits 0.

Vary the probes rather than confirming the happy path once — that is the specific failure this finding is a record of. In particular, run both the leader and no-leader forms of the *same* argv shape; they diverge, and testing only one is what produced both the original wrong claim and the wrong correction to it.

**Recommended model/effort:** Opus 4.8, `high` effort. Upgraded from the original Sonnet recommendation: this is no longer a text edit. It changes `-main`'s argument contract, and the replacement documentation is a claim about parser behavior that must be verified against `cli/parse-args` rather than reasoned about — reasoning about it is what produced the finding, and then the wrong correction to it.

## Sequencing

Batches 1 and 2 are done. Batch 3 is independent of both and is all that remains.

## Cross-Pollination

Two notes for the write-back on the *don't-read-the-code* guide, both now recorded in the review itself:

1. **Findings #1 and #2** — behavioral verification caught what code-reading would have passed. "The design reads as right at the unit; it is wrong at the loop." Batch 1 landing confirmed it: the fix required restructuring the loop's exit contract, not the unit that looked wrong.

2. **Finding #3 and its correction** — the sharper one, because it cuts against the stance rather than supporting it. Behavioral verification produced a confidently wrong general claim *twice, in opposite directions*: the implementing agent generalized from one failing trace without varying the flag; the review generalized from two passing traces without varying the leader. Both had real output on screen. Running the code is not the safeguard; varying the input systematically is. An operator who does not read the code has only probes to reason from, and nothing in a passing probe's output signals which factor went unvaried. **A behavioral claim needs its bisection, not just its trace.**

This plan is itself a small instance of the same hazard: Batches 1 and 2 were marked complete here only after re-running their checks rather than trusting their commit messages, and the file's own note about stale line references was itself stale (it cited a 502-line file; the file is 580 lines).
