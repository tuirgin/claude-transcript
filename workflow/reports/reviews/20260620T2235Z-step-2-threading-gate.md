---
title: "Step 2 Gate Review: Tree-Threading"
date: 2026-06-20 22:35 UTC
---

## What Was Checked

Threading order verified three ways:

1. **Real data — oracle match.** Threaded order compared against the Python oracle's `load_turns` order on the 268-record session. Identical across all 268 records.
2. **Synthetic fixture — reorder exercise.** `references/claude-jsonl/out-of-order.jsonl`: file order C·A·D·B·F deliberately scrambled. Both my implementation and the oracle produced conversation order A·B·C·D with orphan F appended last.
3. **No-root fallback.** Returns file order unchanged when no nil-parent record exists.

## The Call

Gate passed.

## Observation for the Inquiry

Every real Code session JSONL in the corpus (31 files, up to 268 records) has file order already equal to conversation order — single root, no divergence. A do-nothing function (return file order unchanged) would pass the behavioral check on all of them.

The threading only *visibly* earns its place against the synthetic fixture.

This is a concrete instance of "passed the test" underspecifying "actually correct." The guide's gate instruction — "validate behavior at the boundary" — is necessary but not sufficient. The behavioral check needs an additional question: *does the available data at this boundary distinguish a correct implementation from a plausible-but-wrong one?* If not, a synthetic fixture is required before the gate can be declared passed.

The diff gate (rendered Markdown vs. oracle output, Step 2 of the final gate) would eventually catch a threading error. But it can't run until rendering exists. The synthetic fixture is what closes the gap at the threading sub-gate specifically — constructive friction in the SPD sense: build the case that tests the property, not just the case at hand.
