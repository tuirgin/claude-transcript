---
title: Fence-Awareness for strip-rules-before-headings
date: 2026-06-21
status: open
---

## The Bug

`strip-rules-before-headings` ([render.clj:173](../../src/render.clj#L173)) is a
single `str/replace` over the full text of a message:

```clojure
(str/replace text #"(?m)^-{3,}[ \t]*\n\s*(#+ )" "$1")
```

This regex has no knowledge of fenced code blocks. A message containing a YAML
or Markdown snippet inside a triple-backtick fence — where `---` appears as a
document separator and is immediately followed by a line beginning with `#` (a
YAML comment, a shell comment, a Python comment) — would have the `---` inside
the fence silently dropped. This is the same class of latent bug that was
already fixed in `shift-body-headings`.

## The Fix Shape

`shift-body-headings` ([render.clj:197–240](../../src/render.clj#L197-L240))
already implements a correct fence-tracking reduce: it walks lines, opens and
closes a fence state keyed on fence character (backtick vs. tilde), and skips
transformation for lines inside a fence.

The right move is to extract the shared fence-aware line-walk into a named
helper and call it from both functions. Two options:

**Option A — shared `map-outside-fences` helper.** A higher-order function that
takes a `text` string and a line-transform function, applies the transform only
to lines outside fences, and returns the rejoined text. Both
`strip-rules-before-headings` and `shift-body-headings` become callers.

**Option B — rewrite `strip-rules-before-headings` as a reduce.** Port the
function to the same reduce pattern used in `shift-body-headings`, tracking
fence state explicitly. No shared helper; the duplication is modest because the
transform logic is different in each case.

Option A is cleaner if a third pass ever needs fence-awareness (e.g.,
`normalize-list-spacing`). Option B is simpler to review in isolation. Either
is acceptable; state the choice at implementation time.

## Behavioral Check

A test message whose text contains:

````markdown
```yaml
---
# this is a yaml comment
foo: bar
```

---

## Real Heading
````

- **Before the fix:** the `---` inside the fence is matched and stripped (wrong
  output: the fenced block loses its YAML document separator).
- **After the fix:** only the outer `---` immediately before `## Real Heading`
  is stripped; the `---` inside the fence is preserved intact.

Run the tool against a transcript that includes this pattern and diff the output
against the hand-verified expected output to confirm.

## Model and Effort

Sonnet 4.6, `high` effort. This is a targeted, well-specified fix with a clear
behavioral check — no tree-threading complexity or correctness ambiguity that
would warrant escalation.

## Scope

Targeted fix to `strip-rules-before-headings` in
[render.clj](../../src/render.clj). Do not touch parsing, threading, output
structure, or `normalize-list-spacing`. If the shared-helper option is chosen,
`shift-body-headings` is also touched but only to make it a caller — its
behavior must not change.

## When Complete

Move this file to `plans/completed/` with a UTC datestamp prefix matching the
review convention (e.g., `20260621THHmmZ-fence-aware-strip-rules.md`) and add a
review entry in `reviews/` noting what was checked and what the call was.
