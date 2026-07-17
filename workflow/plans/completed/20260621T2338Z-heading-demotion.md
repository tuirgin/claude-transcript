---
title: Enhancement Plan — Demote In-Message Headings by Speaker Level
date: 2026-06-21
status: completed
---

## Problem

Both human and assistant messages can contain their own ATX headings (`# Foo`, `## Bar`). Each turn is rendered under a role heading — `### Human` (level 3) or `#### Assistant` (level 4) — by [role-heading](../../src/render.clj#L217-L222), and the message body is dropped in verbatim by [render-content-blocks](../../src/render.clj#L178-L211). A body heading therefore sits at the wrong depth relative to its turn: a `## Bar` inside an Assistant turn reads as a sibling of `## Messages` and `## Summary`, breaking the document hierarchy.

## Correct Behavior

Demote every ATX heading inside a message body by the speaker's own heading level, so the body nests under the turn:

- Human turn = level 3 → body `# X` becomes `#### X`; body `## Y` becomes `##### Y`.
- Assistant turn = level 4 → body `# X` becomes `##### X`.

The shift amount is **read from the speaker's heading level**, never hard-coded per role. Branching on human-vs-assistant to pick a fixed prefix is the wrong approach: it duplicates a fact (the level) that already exists in the role-heading definition and would silently break if those levels ever change.

## Design Decisions (Settled)

### Where the level comes from — derive and pass down

Factor the role→level mapping out into one place as data, then derive both the emitted heading and the body-shift from it.

1. Introduce a single source of truth, e.g. `role-heading-level` (`{:human 3, :assistant 4}`).
2. Rewrite [role-heading](../../src/render.clj#L217-L222) to build its `#`s from that number rather than from `"### "` / `"#### "` literals.
3. [render-message](../../src/render.clj#L224-L230) looks up the level once and threads it into `render-content-blocks`, which passes it to the new shift pass.

The mapping then exists exactly once; the heading and the shift can never drift out of sync because there is only one fact. The cost is that `render-content-blocks` grows a `level` parameter that the tool-group and list-spacing passes ignore — an honest, cheap tradeoff (the blocks genuinely render differently depending on whose turn they are in).

Rejected alternative — re-parse the level by counting leading `#` off the rendered heading string: it constructs a number, bakes it into a string, then deconstructs the string to recover the number, and catches no class of bug that derive-and-pass-down does not.

### Heading detection — track fenced code, skip it

The shift pass must walk the body line by line, tracking whether it is inside a ` ``` ` or `~~~` fence, and shift only `#` lines **outside** fences. A naive `^#+` regex would corrupt every `#` comment line inside a code block (shell, Python, etc.) and any Markdown shown inside a fenced block. For a tool whose purpose is faithful transcripts of coding sessions, fence-tracking is non-negotiable.

Fence-tracking notes for the build:

- Open and close on a line whose first non-whitespace run is three or more backticks or three or more tildes.
- A fence opened with backticks is closed only by backticks; one opened with tildes only by tildes (do not let one close the other).
- An info string may follow the opening fence (` ```bash `); the closing fence has none.
- Only shift a line as a heading when outside any fence.

## New Function

A new text-transformation pass parallel to [strip-rules-before-headings](../../src/render.clj#L160-L173) and `normalize-list-spacing` — string and level in, string out. Suggested name: `shift-body-headings` (or `demote-headings`). It joins the same per-text-block pipeline inside [render-content-blocks](../../src/render.clj#L194-L196), threaded with the speaker's level.

## Out of Scope (Capture as Later Enhancements)

- **Setext headings.** The operator never authors them, but mixing styles will draw a markdownlint complaint. Detecting Setext (`===` / `---` underlines) and converting to ATX is a separate, later enhancement — not part of this one.
- **Fence-awareness for `strip-rules-before-headings`.** That existing pass is itself a naive regex that does not track fences (a `---` line immediately followed by a `#` line inside a code block would be mis-edited). Lower-risk than the heading case, but the same class of latent bug. Worth fixing on its own, not folded in here.

## Behavioral Check

1. Build a small fixture message body that contains: a top-level `# heading`, a nested `## heading`, a fenced code block whose lines begin with `#` (a shell comment), and a tilde-fenced block containing Markdown headings.
2. Render it once as a Human turn and once as an Assistant turn.
3. Confirm: each body heading is demoted by 3 (Human) / 4 (Assistant); the `#` lines inside both fenced blocks are untouched; the role heading itself is unchanged.
4. Run the tool on both export ZIPs and spot-check a conversation known to contain Claude-authored headings: the document now has a single clean heading hierarchy with no body heading competing with `## Messages` / `## Summary`.

## Model/Effort

Sonnet 4.6, `high` effort is sufficient. The one place with real correctness risk is the fence-tracking state machine — verify it against the fixture above rather than by reading it.

## Inquiry Write-Back (Capture at Build Time)

This enhancement is a clean post-Phase-1 case where the *don't-read-the-code* stance and the diff-gate discipline still hold: the fence-tracking correctness is verifiable entirely through the fixture above, with no source reading required. When this is built, write back to the inquiry on whether requiring-a-property-blind held for a small, isolated change the way it held during the original build — where the behavioral fixture caught (or missed) a fence-tracking bug, and whether directing-then-verifying still felt honest at this smaller scale. Capture it as a note rather than leaving it implicit in the build.
