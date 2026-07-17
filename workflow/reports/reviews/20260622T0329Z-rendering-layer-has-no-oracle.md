---
title: "The Rendering Layer Has No Oracle"
date: 2026-06-22 03:29 UTC
---

## What This Records

The Python script (`references/scripts/code_session_to_transcript.py`) is an oracle
for exactly three dimensions: JSONL structure, threading order, and prose content.
It is **not** an oracle for anything in the Babashka tool's rendering layer. The two
tools target different output formats by design (see
`20260621T0141Z-final-diff-gate.md`), and the rendering layer is precisely where they
diverge.

Concretely, the oracle does not render the things the rendering layer produces:

- It collapses each tool call to a one-line `_[name: target]_` marker; it has no
  `::: Tool :::` fenced divs.
- It merges consecutive same-sender turns into one block and drops tool-only turns,
  so it has no per-turn `### Human` / `#### Assistant` headings.
- It uses `**Sender:**` / `**Timestamp:**` blocks separated by `---`, not YAML front
  matter.

Anything in these areas — heading levels, body-heading nesting, tool-block divs,
front matter, summary formatting — must be verified against the format specification
(`references/markdown/2026-06-20_rediscovering-currying-in-ocaml_20bbd553.md`) and the
Markdown rules themselves. The oracle is silent on all of it.

## The Concrete Instance

The role-based heading-level work in `render/shift-body-headings` had no oracle. An
earlier version of that function added the speaker's level flat to every body heading,
which let a `##` body heading sit directly under a `####` turn — an illegal two-level
Markdown jump — and let a deep source heading run off past `######`.

The fix anchors the shallowest body heading at exactly `speaker-level + 1` and shifts
all body headings by the same amount, preserving relative nesting (a `##`/`###` pair
under a `####` turn becomes `#####`/`######`) and promoting over-deep sources rather
than orphaning them.

Its correctness rests on the Markdown nesting rule, not on any artifact. It was
verified directly against that rule with three cases:

- assistant turn (`####`): shallowest `##` → `#####`, nested `###` → `######`
- human turn (`###`): same body anchors at `####`, nested heading at `#####`
- deep source (`######` under a `####` turn): promoted to `#####`

The Python output could not have constrained this dimension — it never rendered
per-turn headings at all.

## Observation for the Inquiry

This is a second instance of the pattern the final-diff-gate review named: reaching
for a verification artifact outside the dimension it actually models. The first
instance was the plan's character-for-character diff specification. The second was the
reflex — mine — to reconcile a rendering-layer change against the oracle by flagging a
"diff gate regression" that could not exist, because the oracle never modeled heading
levels.

The failure mode is specific to building at a distance: without the operator's hands
in the code, "the oracle" becomes a totem invoked by name rather than a tool with a
known domain of authority. The correction is to keep the oracle's actual scope
explicit — structure, threading, prose — and route every rendering question to the
format spec and the Markdown rules instead.
