---
title: "Write-Back: A Behavioral Claim Needs Its Bisection, Not Just Its Trace"
date: 2026-07-15
subtitle: "Four confident wrong claims about one parser rule, each with a real trace attached"
status: snapshot
---


## Purpose

The second cross-pollination artifact from `claude-transcript-to-md` for the inquiry into testing-as-investigation. The first write-back (`snapshots/20260620T0342Z-dont-read-the-code-writeback.md`) covered Phase 1 and found three ways a behavioral gate can be *too weak* — passing when it should not. This note records a different and sharper failure, surfaced by the `switches` branch code review and its fixes: verification that ran correctly, produced real output, and yielded a **confidently wrong general claim four times in a row**.

It supersedes nothing. The Phase 1 findings stand. This is the case the Phase 1 note could not have produced, because it took a review cycle with multiple independent parties to make the pattern visible.

## The Short Version

One `babashka.cli` parsing rule was described four times by three different parties. Every description was wrong. Every description was supported by a real trace with real output on the screen. Each successive party had read the previous corrections and was explicitly trying not to repeat the error.

The parties were not careless. They were doing exactly what the *don't-read-the-code* stance prescribes: forming claims from observed behavior rather than from reading the implementation. That is the finding. **Running the code is not the safeguard. Varying the input systematically is the safeguard, and the stance does not supply it.**

## The Four Passes

### Pass 1 — The implementing agent

Wrote into `usage-text` and `README.md`: "a flag wedged between two positionals does not [parse]."

**Evidence:** one failing trace, `["--flat" "input.jsonl" "--date-format" "yyyy" "outdir"]`. Real. Reproducible. The flag genuinely was not parsed.

**Unvaried factor:** the leading flag. The agent never ran the same shape without `--flat` in front.

### Pass 2 — The code review

Wrote: "The documented restriction does not exist."

**Evidence:** two passing traces, `["in.zip" "--flat" "out"]` and `["in.zip" "--date-format" "yyyy" "out"]`. Both real. Both parsed correctly, exactly as reported.

**Unvaried factor:** the same one, in the opposite direction. Both probes happened to omit a leading flag — the sole trigger. The review falsified the documented claim correctly, then asserted a replacement claim from evidence that could not support it. It never ran the implementing agent's actual trace.

### Pass 3 — The bisected finding

After the operator routed the finding back to the implementing agent, a proper bisection isolated the real rule: `parse-args` scans flags until the first non-flag token, which switches it into positional mode permanently. So the breaking shape is *a leading flag, then a positional, then another flag*.

**This pass was correct about the parser** — and it is where the pattern gets interesting, because the finding was still wrong about the *tool*. It stated that the swallowed flag lands in `:args`, where `-main` "destructures only `[path out-dir]` and discards the rest," producing default-formatted output and exit 0.

**Unvaried factor:** nobody checked what `:args` destructuring actually binds. For `["--flat" "in.jsonl" "--dry-run" "out"]`, `:args` is `["in.jsonl" "--dry-run" "out"]` — so `out-dir` binds to `"--dry-run"`. The flag is not discarded; it is silently accepted *as the output directory*. `--dry-run`, a flag whose entire purpose is to not touch the filesystem, creates a directory named `--dry-run`. The real defect was worse than the finding that described it.

### Pass 4 — The fix's first implementation

Written by an agent that had read both prior corrections and was explicitly instructed, in the fix plan, to "vary the probes rather than confirming the happy path once — that is the specific failure this finding is a record of."

It implemented the guard literally as the finding specified: reject leftovers past `<out-dir>`. Then it ran the plan's probe set and reported success.

**Unvaried factor:** the flag's *type*. The guard passed the `--date-format` probe while reporting the wrong token — `yyyy`, the flag's value — and never naming `--date-format` at all. Only adding a boolean-flag probe (`--dry-run`) exposed that the guard was inspecting one position too late and structurally could not see the offending flag. The instruction to vary was not sufficient; running the wider probe set was.

### A coda: the line numbers

While correcting the review, this note's own author repeated a claim from the fix plan — that the reviewed file "was 502 lines" — without checking. It was 580. The figure 502 corresponds to no committed state of the file. The review's citations to lines 749-756 and 713-726 exceed even the pre-fix file's length and never resolved against anything.

Four passes on the parser rule, and a fifth instance of the identical failure in the *documentation of* the failure, committed by the party writing it up.

## What This Says to the Guide

### The stance's central claim needs a qualifier

*Don't-read-the-code* holds that behavioral verification is the trustworthy check — that running the thing beats reasoning about the thing. The Phase 1 write-back supported this. This case does not contradict it so much as locate its boundary:

> A probe demonstrates exactly what it varied, and nothing more. Nothing in a passing probe's output signals which factor went unvaried.

An unvaried probe is an anecdote with a transcript attached. It reads as evidence *precisely because the output is real* — that realness is what makes the overgeneralization feel safe. Reading the source would have caught passes 3 and 4 in about ninety seconds: the destructuring form `[path out-dir]` sitting next to a three-element `:args` vector is visible on inspection in a way it is not visible in output.

This is the first case in this project where the stance's prohibition was *load-bearing on the error* rather than incidental to it.

### Why the error survived four increasingly careful passes

Each new claim was checked against exactly the cases that motivated it. That is the mechanism, and it is self-reinforcing rather than self-correcting: the trace that prompts a hypothesis is the worst possible test of it, because it is guaranteed to pass. Every pass was more careful than the last and still shipped a wrong general claim.

Awareness did not help. Pass 4 had both corrections in front of it and a written instruction naming this exact hazard. It varied the probes — along the axis the *previous* failure had used (the leader), not the axis its own claim depended on (the flag type). Knowing the pattern is not the same as knowing which factor your current claim rests on.

### What actually caught it, each time

Worth being precise, because none of these were the gate set:

1. **Pass 1 → 2:** an independent reviewer with different priors, who happened to probe differently.
2. **Pass 2 → 3:** the operator declining to act on a review finding, and routing it back to the implementing agent — which then declined to generalize beyond its evidence and proposed the bisection.
3. **Pass 3 → 4:** an implementation attempt. Writing the guard forced the question "past *which* position?", which the finding's prose had glossed.
4. **Pass 4 → correct:** widening the probe set along an axis nobody had named, during a check that was expected to be a formality.

Two of the four were social, not technical. One was the accident of implementation forcing a specificity that prose allowed to stay vague. The recovery repeatedly depended on an agent saying *I cannot state that with confidence* rather than producing a plausible rule on request — and on an operator treating a verified finding as a proposal rather than a fact.

**A review finding is not self-certifying merely because it was verified behaviorally.**

### The practical rule

For the guide, stated as directly as the evidence supports:

> **A behavioral claim needs its bisection, not just its trace.** Before writing a general rule into any document — help text, review finding, plan, or code comment — name the factor the claim depends on and run the probe with that factor flipped. If the claim is "X breaks," run the nearest thing to X that should *not* break. A claim that has only been tested on the cases that suggested it has not been tested.

The corollary, for operators working under the stance: your picture of behavior is exactly as good as your coverage of the input space, and you have no signal telling you where that coverage is thin. The stance removes the check that would tell you — so the bisection discipline is not optional rigor, it is the replacement for the thing you gave up.

## Net Assessment

The `switches` review was, by the numbers, a success: five CONFIRMED findings, all real, all fixed. Findings #1 and #2 are a clean win for the stance — behavioral verification caught a mid-loop abort that reads as correct and even careful at the unit level. That result stands and is worth keeping.

But Finding #3 cost four passes, three parties, and two documents' worth of corrections to get right, and it was the *cheapest-looking* finding in the review — filed as a documentation nit, originally scheduled as a text edit at Sonnet effort. The finding that looked like a wording fix was the one that concealed a spurious-directory-creation bug and four consecutive wrong mechanisms.

That inversion is the durable lesson. The Phase 1 write-back found that a gate's letter can diverge from its purpose. This one finds something less comfortable: **the gate can execute perfectly, produce real output, and certify a claim that is wrong — repeatedly, and with increasing confidence at each pass.** Behavioral verification is necessary and it is not sufficient, and the specific thing it fails to supply is the discipline of varying what you did not think to vary.
