---
title: "Write-Back: Dogfooding Don't-Read-the-Code on a Real Build"
date: 2026-06-20
subtitle: "What the gates surfaced across Phase 1 of claude-transcript-to-md"
status: snapshot
---

## Purpose

This is the cross-pollination artifact the project exists to produce for the larger
inquiry into testing-as-investigation. The tool is the by-product; this note is the
high-value output — an explicit account of what dogfooding the *don't-read-the-code*
guide on a real, wanted build actually surfaced.

The project built a Babashka/Clojure tool that converts Claude conversation exports
(Code session JSONL and Chat export ZIPs) to Pandoc Markdown. The operator directed
and verified by behavior; the agent wrote the Clojure. The discipline under test was
the guide's gate set, applied honestly across five build steps and two diff gates.

## The Central Finding: A Gate Can Be Right in Spirit and Wrong in Letter

The strongest result is from the final diff gate. The plan and CLAUDE.md specified a
character-for-character diff of the tool's output against the Python oracle script.
Taken literally, **that gate would have failed a correct tool.**

The oracle and the tool target different output formats by design. The oracle emits a
terse "prose-only" transcript — consecutive same-sender turns merged, tool-only turns
dropped, tool calls collapsed to one-line markers. The tool emits the richer
Chat-Pandoc format — per-turn headings, full tool blocks as fenced divs, YAML front
matter. A raw line diff is 544 vs. 1539 lines. The entire gap is intended.

The resolution was to ask what the oracle is genuinely an oracle *for*: not the
surface formatting, but the **threading order and prose content** — the load-bearing
logic where a bug produces plausible-but-wrong output. Those two dimensions were
extracted from both tools at the data level and diffed: identical across both
sessions (150 and 268 records, zero mismatches).

The lesson for the inquiry: a behavioral gate is a claim about *what correctness
means at this boundary*. When the reference artifact and the system under test differ
by design, executing the gate against its letter tests the wrong thing. The gate must
be reinterpreted against its purpose. "Validate behavior at the boundary" is
necessary but underspecified — it needs the companion question: *what is the
reference actually a reference for, and does diffing against it distinguish correct
from plausible-but-wrong?*

## The Companion Finding: The Gate Earned Its Place Incidentally

The threading check at the final gate found nothing wrong — the Step 2 synthetic
fixture had already secured the threading logic. What the final gate *did* catch were
two identity defects in the Code adapter: the title was the raw filename, and the
conversation UUID was randomly generated. Both surfaced only because producing a real
output artifact forced a close look at the output filenames.

This echoes the Step 2 observation (`reviews/20260620T2235Z-step-2-threading-gate.md`): the value of
a gate is often not in the property it was designed to check but in the scrutiny that
running it for real demands. The diff gate's nominal job was threading correctness;
its actual yield was the filename/identity defects that only became visible when the
tool wrote files a human would name and find.

## Where Behavioral Verification Required Reading the Source Data

A separate friction point at Step 5 (output nesting): several output files were
empty. "The file is empty" was ambiguous between three causes — a parsing bug, a
genuinely empty source conversation, or a mixed case (empty human prompt, real
assistant response). Behavioral output alone could not distinguish them.

Resolving it required going back to the raw export ZIP and reading the source *data*
(not the source *code*). Six conversations had `content: []` on every message
(aborted/zero-input sessions); one had an empty human prompt but real assistant tool
calls. The distinction drove a product decision — filter all-empty conversations,
keep mixed cases as faithful records.

The don't-read-the-code stance prohibits reading the implementation. It does not
prohibit — and in fact requires — reading the input and output data closely. The line
the guide draws is between the *code* and the *behavior+data*, and this case made the
distinction concrete: the investigation that resolved the ambiguity was entirely on
the data side of that line.

## Where the Gates Held Cleanly

- **Stop at unit boundaries (Gate 1).** Each build step stopped at its boundary and
  presented a behavioral check before proceeding. No step rolled into the next
  without release. This held without strain.
- **Stop before changing your own rules (Gate 3).** The CLAUDE.md phase-state flip
  from Phase 1 to Phase 2 was proposed and held for approval rather than applied
  unilaterally — even though it was the obvious closing action. The gate did real
  work here: it forced the change to be surfaced as a decision rather than buried in
  a batch of file edits.
- **Synthetic fixtures as constructive friction (Step 2).** The threading logic only
  *visibly* earned its place against a deliberately scrambled synthetic fixture,
  because every real session in the corpus already had file order equal to
  conversation order. A do-nothing implementation would have passed the behavioral
  check on all real data. This is documented in the Step 2 review and is itself a
  finding: behavioral checks must include the question of whether the available data
  distinguishes a correct implementation from a plausible-but-wrong one — and if not,
  a constructed case is required before the gate can be declared passed.

## Net Assessment

The don't-read-the-code stance produced a working, legible, personally-useful tool
without the operator reading the implementation in detail. The gate set was
load-bearing throughout, but the most valuable lessons were about the *limits* of
behavioral gates as written:

1. A gate's letter can diverge from its purpose when the reference artifact differs
   from the system under test by design.
2. A behavioral check can pass on all real data while failing to exercise the logic
   it claims to verify; synthetic fixtures close that gap.
3. Behavioral verification routinely requires reading input/output *data* closely —
   this is inside the stance, not a violation of it.

Each of these is a place where "passed the test" underspecified "actually correct,"
and each was caught by reinterpreting or supplementing the gate rather than by
abandoning the stance.
