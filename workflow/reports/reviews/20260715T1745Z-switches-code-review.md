---
title: "Code Review — CLI Switches Branch"
date: 2026-07-15 17:45 UTC
status: findings
---


## What This Records

A high-effort correctness review of the `switches` branch (`git diff main...HEAD`), which
adds `--flat`, the reworked filename timestamp plus `--date-format`, `--dry-run` and the
collision policy (`--overwrite` / `--skip-existing`), and `--tool-verbosity` /
`--truncate-lines`, all on top of a new `babashka.cli` argument-parsing foundation.

Every finding below was verified behaviorally against the reference fixtures
(`references/claude-exports/07-days/…batch-0000.zip` and
`references/claude-jsonl/b93daf28-…jsonl`), not by reading the source alone. Five findings
survived, all CONFIRMED. The two most severe share a single root cause.

**Status as of 2026-07-15 — read this before acting on any finding.** All five findings are
fixed and verified (commits `e26e9a5`, `10e95f1`, plus the Batch 3 work). This document is
now a historical record, not a work list.

Two cautions for anyone reading it cold:

- **Line references throughout are to the pre-fix file and mostly do not resolve.** The
  branch was 580 lines when reviewed and is 616 now; the fixes moved everything. Several
  citations (749-756, 713-726) exceed even the pre-fix file's length and never resolved
  against any committed state. Each finding notes where its subject actually is today, or
  that the function no longer exists.
- **Finding 3's stated mechanism is wrong**, and was corrected twice — once during review
  (see "Correction to Finding 3") and once during implementation (see "Correction to the
  Correction"). The wrong versions are deliberately preserved: the sequence of successive
  confident wrong claims is what this finding turned out to be *about*, and it is the
  subject of the write-back snapshot
  `snapshots/20260715T1825Z-behavioral-claims-need-bisection.md`.


## Findings

### 1. `--dry-run` aborts on the first collision instead of previewing every conversation

`resolve-write-action` returns `:error` under the default collision policy, and
`write-conversation` handles `:error` by calling `System/exit 1` — inside the
per-conversation `doseq` in `-main` (then at lines 229 and 489-498).

*Line references in this finding are to the pre-fix file and no longer resolve. The fix
(commit `e26e9a5`) replaced `write-conversation` with the `plan-conversation-write` /
`execute-planned-write` split that exists today, so there is no current line to repoint to.*

Because dry-run reporting happens *after* the collision check, a dry run under the default
policy never reaches its reporting branch for a tree that already has any converted file in it.

**Verified:** populate `<out-dir>` from the 07-day ZIP (12 conversations), then run
`--dry-run <zip> <out-dir>`. Observed output:

```text
ERROR: output path already exists: …\2026-06-20-181249Z_babashka-compared…f18cc261.md
  Use --overwrite to replace it or --skip-existing to leave it alone.
```

Exit code 1. Nothing is reported about the other 11 conversations. This contradicts the
README and `usage-text`, which both promise dry-run "reports what would happen — write,
overwrite, or skip — **for every conversation** without touching the filesystem." A full
preview before committing is the exact reason a user reaches for dry-run, and it is the one
thing this path does not deliver.

### 2. A real multi-conversation run aborts mid-stream under the default policy

Same root cause as #1: the `System/exit 1` on `:error` fires inside the loop, so on a real
(non-dry) run the tool writes conversations until it meets the first already-existing path,
then halts — a partial run (then at line 226; see the note in #1 — this reference is
pre-fix and does not resolve against the current file).

**Verified:** from a fully populated tree, delete only the first-processed file and re-run
`<zip> <out-dir>` with defaults. Observed:

```text
wrote …\2026-06-20-181249Z_babashka-compared…f18cc261.md
ERROR: output path already exists: …\2026-06-20-161039Z_rediscovering-currying…20bbd553.md
  Use --overwrite to replace it or --skip-existing to leave it alone.
```

One file written, then abort. The README describes the intended workflow as the tool
"merges new conversations into the existing tree" — but any re-exported ZIP contains
previously-converted conversations, so the default policy aborts on the first of them and
never reaches the genuinely new ones. The `:error` default is a reasonable fit for the
single-conversation `.jsonl` case; it is at odds with the documented multi-conversation
merge workflow.

**Shared remedy for #1 and #2:** `:error` should collect all colliding paths and report
them (then exit non-zero) after the pass, rather than exiting on first sight. That makes
dry-run show the full picture *and* makes a real run name every conflict at once, while
still refusing to write when unresolved collisions exist.

### 3. Documentation misstates the real flag/positional restriction

*Revised twice on 2026-07-15. See "Correction to Finding 3" for what the first pass got
wrong, and "Correction to the Correction" for what the bisected version still got wrong —
the mechanism stated below in "Why this matters more than a wording nit" is inaccurate and
is retained only as a record of what was believed at the time.*

`usage-text` (then at lines 267-270; `usage-text` is now at
[transcript_to_md.clj:284](../src/transcript_to_md.clj#L284)) and the
README both state that grouping flags between the two positionals fails to parse: "a flag
wedged between two positionals does not [parse]."

A real restriction exists, but this is not it. The claim is wrong in both directions: it
forbids shapes that work, and it fails to describe the shape that actually breaks.

**The actual rule.** `babashka.cli/parse-args` scans flags until it meets the first non-flag
token. That token switches it into positional mode **permanently** — every later token lands
in `:args` verbatim, flags included. It never switches back. When no flag leads, it begins in
positional mode, collects the leading positionals, and flag-scanning resumes and then
continues — which is why "flag between positionals" parses fine.

So the breaking shape is narrower and more specific than documented: **a flag before the
first positional, and another flag after it, with a positional in between.** Verified:

```clojure
;; BREAKS — leading flag, then a flag after a positional (the agent's original trace)
(cli/parse-args ["--flat" "input.jsonl" "--date-format" "yyyy" "outdir"] spec)
;; => {:args ["input.jsonl" "--date-format" "yyyy" "outdir"], :opts {:flat true}}

;; SAME SHAPE, no leading flag — parses correctly
(cli/parse-args ["input.jsonl" "--date-format" "yyyy" "outdir"] spec)
;; => {:args ["input.jsonl" "outdir"], :opts {:date-format "yyyy"}}
```

It is not about flag type — a boolean interior flag fails identically
(`["--flat" "input.jsonl" "--dry-run" "outdir"]` → `:args ["input.jsonl" "--dry-run" "outdir"]`).
It is not about the interior position per se — with no leader, both a boolean and a
value-taking interior flag parse. The leading flag is the sole trigger.

**Both documented bookend forms are in fact safe**, which is what the docs should say:

```clojure
(cli/parse-args ["--flat" "--dry-run" "--date-format" "yyyy" "in.zip" "out"] spec)
;; => {:args ["in.zip" "out"], :opts {:flat true, :dry-run true, :date-format "yyyy"}}

(cli/parse-args ["in.zip" "out" "--flat" "--dry-run" "--date-format" "yyyy"] spec)
;; => {:args ["in.zip" "out"], :opts {:flat true, :dry-run true, :date-format "yyyy"}}
```

**Why this matters more than a wording nit.** The failure is silent. `--date-format yyyy`
lands in `:args`, where `-main` destructures only `[path out-dir]` and discards the rest — so
the flag is neither honored nor rejected. The user gets default-formatted filenames and no
error. The current doc actively misdirects: it tells users to avoid a shape that works while
leaving the shape that silently drops a flag undescribed.

> **Superseded 2026-07-15.** The sentence above — "discards the rest" — is wrong, and the
> real behavior is worse than it describes. `-main` does not discard the swallowed flag; it
> *binds it as `<out-dir>`*. See "Correction to the Correction" below. The paragraph is kept
> as written because the sequence of three successive wrong mechanisms is this finding's
> actual subject.

The advice to "group flags before or after the positionals" happens to be sound; the stated
reason is not. Replace the parenthetical with the real rule — flags may lead or trail, but
once a positional appears, a leading flag makes every later flag inert.

**Consider fixing the code, not just the doc.** A silently ignored flag is a poor contract
regardless of what the help text says. `-main` could reject unconsumed `:args` beyond the two
positionals — anything left over that starts with `--` is a user error worth an exit, not a
shrug. That would make the documentation caveat unnecessary rather than merely accurate.

### 4. `--truncate-lines` is unvalidated, beside a validated `--tool-verbosity`

`resolve-render-opts` rejects an unrecognized `--tool-verbosity` with a clear exit, but
applies no bound check to `--truncate-lines` two lines below (then at lines 749-756;
`resolve-render-opts` is now at
[transcript_to_md.clj:507](../src/transcript_to_md.clj#L507)). A zero or negative
value flows straight into `truncate-value-lines`
([render.clj:79](../src/render.clj#L79)), where `dropped = (- count limit)` inflates
past the real line count for negative limits.

**Verified end-to-end** with `--tool-verbosity truncated --truncate-lines -3`: every
multi-line value is dropped entirely and the marker over-reports, e.g. a 19-line value emits
`... (22 more lines truncated)`. `--truncate-lines 0` yields a block whose value is nothing
but the marker. Both are user error, but the sibling flag is guarded and this one is not.

### 5. `--date-format ""` produces a malformed leading-underscore filename

`validate-date-format` only guards against patterns that throw (then at lines 713-726;
`validate-date-format` is now at
[transcript_to_md.clj:467](../src/transcript_to_md.clj#L467)). An empty string is
truthy in Clojure, so the `when date-format` branch runs, and `DateTimeFormatter/ofPattern
""` is legal and formats to nothing.

**Verified:** `--date-format "" --flat <input> <out-dir>` writes
`_review-human-gated-agentic-workflow-seed_b93daf28.md` — an empty timestamp segment with a
stranded leading underscore, produced silently rather than rejected.


## Correction to Finding 3

The first pass of this review wrote: "The documented restriction does not exist." That was
overstated, and it was overstated by the same mechanism that produced the defect it was
flagging.

The restriction does exist. The review ran two probes — `["in.zip" "--flat" "out"]` and
`["in.zip" "--date-format" "yyyy" "out"]` — saw both parse, and generalized to "no such
restriction." Both probes happened to omit a leading flag, which is the sole trigger. The
review never tested the implementing agent's actual trace, which had one. So the review
falsified the documented claim (correctly) and then asserted a replacement claim (wrongly)
from evidence that could not support it.

That is the same error as the original: **generalizing a rule from unvaried cases.** The
implementing agent generalized from one failing trace without varying the flag; the review
generalized from two passing traces without varying the leader. Symmetric failure, opposite
sign. The agent's report deserves credit here — it stated precisely what it had observed,
declined to state the general rule it could not support, and proposed the bisection that
resolved it. That refusal is what surfaced the review's own gap.

The finding above is revised to the bisected rule. The operator's instinct to route the
finding back to the implementing agent before acting on it is what caught this; a review
finding is not self-certifying merely because it was verified behaviorally. **What a probe
demonstrates is bounded by what the probe varied**, and neither party checked that bound
before writing a general claim into a document.


## Correction to the Correction

*Added 2026-07-15, while implementing the fix the bisected finding called for.*

The bisected rule above is correct about `babashka.cli`. It is wrong about this tool, and it
was wrong in a way that understated the defect.

Finding 3 states that `cli/parse-args` returns the swallowed flag in `:args` and that `-main`
"destructures only `[path out-dir]` and discards the rest." The first half holds. The second
half misidentifies which line does the damage, and the difference is not academic:

```clojure
(cli/parse-args ["--flat" "in.jsonl" "--dry-run" "out"] spec)
;; => {:args ["in.jsonl" "--dry-run" "out"], :opts {:flat true}}
```

`:args` is `["in.jsonl" "--dry-run" "out"]` — three tokens. Destructuring `[path out-dir]`
therefore binds `out-dir` to **`"--dry-run"`**, not to `"out"`. The flag is not discarded. It
is silently accepted *as the output directory*, and `"out"` — the directory the user actually
named — is what gets dropped.

**Verified against the pre-fix code:** `--flat <input> --dry-run <out-dir>` does not merely
ignore `--dry-run` and write default-formatted filenames, as the finding claims. It creates a
directory literally named `--dry-run` and writes the transcript into it. A flag whose entire
purpose is *to not touch the filesystem* causes a spurious directory to be created. The
same holds for any leading-flag + interior-flag invocation.

This has a direct consequence for the fix, which is why it surfaced at implementation time: a
guard that inspects "leftovers past `<out-dir>`" is checking one position too late and cannot
see the offending flag at all. The guard must inspect everything past `<input>`. An initial
implementation that followed the finding's mechanism literally passed the `--date-format`
probe while reporting the wrong token (`yyyy`, the flag's *value*) and failed to name the
flag at all under `--dry-run`. It took varying the flag's *type* — valued versus boolean — to
expose that the guard was structurally misplaced rather than merely mis-worded.

**Three passes, three wrong mechanisms, three real traces.** The implementing agent
generalized from one failing trace without varying the flag. The review generalized from two
passing traces without varying the leader. The fix's first implementation generalized from
one valued-flag trace without varying the flag type — and that was written by an agent that
had just read both prior corrections and been explicitly instructed to vary its probes. The
instruction was not sufficient; running the wider probe set was. Each pass was *more* careful
than the last and still shipped a wrong general claim, because each new claim was checked
against exactly the cases that motivated it.


## Cross-Pollination Note

Findings #1 and #2 are a clean instance of a gate the *don't-read-the-code* stance depends
on: **behavioral verification caught what code-reading would likely have passed.** Reading
`resolve-write-action` and `write-conversation` in isolation, the `:error` → `System/exit`
path looks correct and even careful (it refuses to clobber). The defect only appears once you
run the actual documented workflow — an incremental re-export into a populated tree — and
watch the process abort mid-pass. The design reads as right at the unit; it is wrong at the
loop. That is precisely the "plausible-but-wrong" shape the project's diff-gate discipline
exists to surface, recurring here at the CLI-behavior layer rather than the threading layer.

Finding #3 and its correction carry a second, sharper lesson for the guide — one that cuts
against a claim the *don't-read-the-code* stance leans on. The stance holds that behavioral
verification is the trustworthy check. Here, behavioral verification produced a **confidently
wrong general claim, twice, in opposite directions** — because both parties ran real probes
and then generalized past what those probes varied. Running the code is not the safeguard;
*varying the input systematically* is. An unvaried probe is an anecdote with a transcript
attached, and it reads as evidence precisely because the output is real.

This is a live hazard for the stance rather than a footnote to it. An operator who does not
read the code has only probes to reason from, so their picture of behavior is exactly as good
as their coverage of the input space — and nothing in the output of a passing probe signals
which factor went unvaried. The guide should say so directly: **a behavioral claim needs its
bisection, not just its trace.** The mechanism that caught it here was social, not technical
— the operator carried the finding back to the implementing agent, and the agent declined to
generalize beyond its evidence. Worth noting that the recovery depended on an agent saying "I
can't state that with confidence" rather than producing a plausible rule on request.
