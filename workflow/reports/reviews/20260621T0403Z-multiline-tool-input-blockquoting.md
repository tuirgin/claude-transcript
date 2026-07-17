---
title: "Fix: Multi-Line Tool-Input Blockquoting"
date: 2026-06-21 04:03 UTC
---

## The Defect

In the Code adapter output, a tool call whose input contained a multi-line value
— most notably a Write tool's `content` field carrying an entire file — rendered
with only the first line blockquoted. `render-tool-use-entry` built each input
pair as `(str "> - " (name k) ": " v)`, which prefixes `> ` to the first line
only; the value's embedded newlines produced subsequent lines with no blockquote
prefix.

The consequence: file content with its own YAML `---` fences and `##` headings
leaked out of the `::: Tool :::` fenced div and rendered as top-level markdown.
A `---\n## heading` inside a written file's content surfaced as a real horizontal
rule and heading in the transcript.

This was surfaced as a deferred item during the reflexive-horizontal-rule cleanup
(`reviews/` history / commit cce9069). It was deliberately left untouched then,
because (1) it is a distinct tool-input-rendering issue, not the reflexive-
separator problem, and (2) the leaked `---` was *legitimate content* (a real YAML
fence in a file being authored), so the rule-stripping pass correctly did not
remove it — stripping would have corrupted the represented content.

## The Fix

Added `render-input-pair` in `render.clj`. A single-line value renders inline as
before: `> - key: value`. A multi-line value renders the key on its own line and
carries every value line under the blockquote:

```
> - content:
> ---
> title: "..."
> ---
>
> ## Heading
```

This keeps all embedded content inside the fenced div, where it cannot be parsed
as top-level markdown. `render-tool-use-entry` now delegates each pair to
`render-input-pair`.

## Verification

- The previously-leaking Write content (session `b93daf28`) now renders fully
  blockquoted; the fenced div closes correctly after the content.
- Document-wide scan of the Code output: zero top-level rule-before-heading, zero
  top-level bare `---` in the body.
- Single-line inputs unchanged (still inline).
- Full Chat-export run: 203 files, zero errors.

## The Call

Fixed.
