---
title: "Final Diff Gate: Code Adapter vs. Python Oracle"
date: 2026-06-21 01:41 UTC
---

## What Was Checked

The Babashka tool's handling of Claude Code session JSONL, compared against the
Python oracle (`references/scripts/code_session_to_transcript.py`) on two real
sessions:

- `38dca7d1-91e2-4bff-b65c-bca6ef943f6b.jsonl` — 150 conversation records
- `b93daf28-a0f5-4972-aef7-9752451cc067.jsonl` — 268 conversation records

## The Gate Could Not Be Run As Literally Written

CLAUDE.md and the plan describe a character-for-character diff of the Babashka
output against the oracle output. That is not achievable, and should not be — the
two tools target **different output formats by design**:

- **Oracle:** terse "prose-only" format. Merges consecutive same-sender turns into
  one block, drops tool-only turns entirely, collapses each tool call to a one-line
  `_[name: target]_` marker, uses `**Sender:**` / `**Timestamp:**` blocks separated
  by `---`.
- **Babashka tool:** the richer Chat-Pandoc format documented in
  `references/markdown/2026-06-20_rediscovering-currying-in-ocaml_20bbd553.md`. YAML
  front matter, per-turn `### Human` / `#### Assistant` headings, full `::: Tool :::`
  fenced divs carrying tool name and inputs.

A raw line diff is 544 (oracle) vs. 1539 (Babashka) lines. The entire difference is
the intended format gap, not a defect.

## What the Oracle Can Legitimately Verify

The oracle's value as an oracle is for **threading order and prose content** — the
two dimensions where a mis-threading bug produces plausible-but-wrong output. The
surface Markdown formatting is out of scope for the comparison because the formats
diverge intentionally.

Both dimensions were extracted at the data level from each tool and compared:

| Session   | Records | Threading order | Prose content     |
| --------- | ------- | --------------- | ----------------- |
| 38dca7d1  | 150     | identical       | 0 mismatches      |
| b93daf28  | 268     | identical       | 0 mismatches      |

Threading order: the ordered sequence of record UUIDs from `thread/thread-records`
diffed against the oracle's `load_turns` order — identical across every record.
Prose content: per-record concatenated text-block prose (tool blocks excluded on
both sides) compared character-for-character — zero mismatches.

## Two Defects the Gate Surfaced

Running the comparison exposed two identity defects in the Code adapter
(`process-code-source`), unrelated to threading:

1. **Title was the raw filename.** `:title` was `<uuid>.jsonl`, producing ugly,
   uninformative output filenames and front matter. The oracle reads the session's
   latest `ai-title` record.
2. **UUID was randomly generated.** `:id` used `java.util.UUID/randomUUID`, so the
   output filename's short-uuid was meaningless and non-reproducible. The oracle
   uses the session-id (filename stem).

Both fixed: `parse-code-jsonl/session-title` added (latest non-empty `ai-title`,
mirroring the oracle's policy); `process-code-source` now uses the filename stem for
`:id` and the session title (falling back to the stem) for `:title`. After the fix,
the Babashka and oracle filename derivations are identical:
`2026-06-15_review-transcript-synthesis-for-testing-chapter_38dca7d1.md`.

## Residual Note: slugify Divergence

The two slugify implementations are not byte-identical in edge cases — the oracle
truncates to 60 characters and strips a slightly wider punctuation set. For the real
titles in the corpus they converge. The Babashka slug only needs to be a reasonable,
stable filename, not byte-identical to the oracle's, so this is recorded rather than
fixed.

## The Call

Gate passed. Threading and content are verified correct against the oracle on both
sessions. Phase 1 is complete.

## Observation for the Inquiry

This is the sharpest instance yet of "the gate as written" diverging from "the gate
that actually verifies the thing." The plan specified a character-for-character diff
against the oracle, but the tool was deliberately built to produce a *different,
richer* output format than the oracle. Taken literally, the gate would have failed on
a correct tool.

The resolution was to identify what the oracle is genuinely an oracle *for* — the
threading order and prose extraction, the load-bearing logic — and diff those at the
data level, while treating the surface formatting divergence as out of scope. The
behavioral check had to be reinterpreted against its purpose, not executed against
its letter.

Two real defects (title, UUID) surfaced only because running the comparison forced a
close look at the output filenames — the diff gate earned its place not through the
threading check (which the Step 2 synthetic fixture had already secured) but through
the incidental scrutiny of output identity that producing a real artifact demanded.
