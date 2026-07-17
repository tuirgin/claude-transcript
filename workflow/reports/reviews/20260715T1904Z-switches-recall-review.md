---
title: "Code Review — Switches Branch, Recall Pass"
date: 2026-07-15 19:04 UTC
status: findings
---


## What This Records

An extra-high-recall correctness review of the `switches` branch (`git diff main...HEAD`), run after the five findings of [20260715T1745Z-switches-code-review.md](20260715T1745Z-switches-code-review.md) were fixed and archived. The branch under review is the post-fix state: commits through `f2d50aa`, with `src/transcript_to_md.clj` at 616 lines and `src/render.clj` at 518.

The earlier review optimized for confident findings. This one optimized for recall — surfacing anything real even at the cost of false positives. Fifteen findings survived: thirteen CONFIRMED behaviorally, two marked PLAUSIBLE where the failure is reachable by construction but could not be provoked from the reference fixtures.

Every claim below was probed against the running tool or the actual library, never asserted from reading alone. Where a probe corrected me, the correction is recorded rather than smoothed over — one of my starting hypotheses (that trailing flags fail to parse) was **false**, and the probe killed it before it reached this document.

**The headline:** `transcript-to-md --flat session.jsonl --dry-run` performs a real write into a directory named `--dry-run`. This is the same defect the previous review's Finding 3 chased through four passes. It is not a regression — it is the part of that defect the fix did not reach.


## Verification Method

Findings were probed at three levels, chosen by what the claim actually rested on:

- **Library level** — `cli/parse-args` called directly with hand-built argv vectors, to establish parser behavior without the tool's own logic in the path.
- **Function level** — `render/render-tool-group` and `transcript-to-md/conversation-output-path` called directly from `bb`, to isolate rendering and path construction from argument parsing.
- **End-to-end** — the real binary against `references/claude-jsonl/38dca7d1-…jsonl` and `references/claude-exports/07-days/…batch-0000.zip`, writing into a scratch tree outside the repository.

Markdown claims were checked with `pandoc` rather than by reading the emitted text and reasoning about how it would render. That mattered: see Finding 2, where the instrument is the whole finding.


## Findings

### 1. A single stranded flag is silently accepted as `<out-dir>` — `--dry-run` performs a real write

`reject-unparsed-args` ([transcript_to_md.clj:551](../src/transcript_to_md.clj#L551)) guards on `(seq (rest after-input))`. That fires only when two or more tokens follow `<input>`. A single stranded flag never reaches the guard and is bound as `<out-dir>` one line later at [transcript_to_md.clj:570](../src/transcript_to_md.clj#L570).

**Verified end-to-end:**

```text
$ transcript-to-md --flat session.jsonl --dry-run
wrote --dry-run\2026-06-15-231134Z_review-transcript-synthesis-for-testing-chapter_38dca7d1.md

$ find . -type d
./--dry-run
```

The user asked for a preview that touches nothing and got a real conversion into a directory named `--dry-run`. `--overwrite` behaves identically, writing into `./--overwrite/`.

The function's own docstring ([transcript_to_md.clj:538-540](../src/transcript_to_md.clj#L538-L540)) names this exact scenario, down to the directory name, as the thing it exists to prevent:

> Unparsed tokens are inspected here rather than destructured away: bind `<out-dir>` before checking and an unparsed flag is silently accepted *as* the out-dir, writing output into a directory named `--dry-run`.

The analysis was right. The guard is off by one.

**Bisected — the axis is leftover count, not flag type.** This is the fifth pass on the lineage the [bisection snapshot](../snapshots/20260715T1825Z-behavioral-claims-need-bisection.md) records, so the claim is stated only with both axes varied and a control:

argv shape                          Leftovers   Result
---------------------------------   ---------   --------------------------------------------
`--flat <in> --date-format P out`   2           rejected correctly
`--flat <in> --dry-run out`         2           rejected correctly
`--flat <in> --date-format`         1           **wrote `--date-format\…md`**
`--flat <in> --dry-run`             1           **wrote `--dry-run\…md`**
`--flat <in> realout`               1           wrote `realout\…md` (control — must keep working)

Pass 4's axis (valued versus boolean flag) is **closed** — the guard handles both at two leftovers. The open axis is **count**: at exactly one leftover, both flag types are swallowed. The control matters as much as the failures: a bare single leftover is a legitimate `<out-dir>` and must keep working, so the fix cannot simply reject all single leftovers.

**Why the fix did not reach this.** The implementation is faithful to what the plan directed. [Batch 3](../plans/completed/20260715T1825Z-switches-review-fixes.md) settled the contract as a **count** rule:

> **Settled 2026-07-15: reject every leftover token, not just flag-shaped ones.** … Do not branch on whether the leftover starts with `-`. … One rule: anything past the second positional is an error.

That rule is complete for positions three and beyond and the implementation honors it exactly. It simply never addressed position two — the `<out-dir>` slot itself. A count-based rule structurally cannot see a flag sitting *inside* the allowed count, because at that position **shape is the only thing distinguishing a legitimate `<out-dir>` from a swallowed flag**. The gap is in the contract, not in the coding of it.

**The `--` tradeoff already licenses the fix.** The plan declined to branch on shape partly because a `--`-escaped literal is indistinguishable from a swallowed flag. I re-verified rather than inherit the claim:

```clojure
(cli/parse-args ["in.zip" "--" "--flat"] spec)
;; => {:args ["in.zip" "--flat"], :opts {}}
```

It holds — an out-dir deliberately escaped to the literal name `--flat` is indistinguishable at position two. But the plan already accepted that consequence in the same breath: "escaping a flag only to have it dropped is the same silent failure, so both are rejected." Extending the shape check to position two is consistent with the tradeoff the plan already made, not a reversal of it.

### 2. `--tool-verbosity off` renders the audit trail as one run-on line

`render-tool-group` ([render.clj:191](../src/render.clj#L191)) drops the `[">"]` separator in its `off?` branch that the non-`off` branch supplies. Consecutive tool-name lines land in one blockquote with nothing between them.

**Verified at function level** — `(render/render-tool-group two-uses {:tool-verbosity :off})`:

```text
::: Tool
> **Tool: Read**
> **Tool: Grep**
:::
```

**Verified with pandoc, not by reading.** Two adjacent blockquote lines are one paragraph, so this renders run-on:

```text
$ pandoc -f markdown -t plain off.md
  Tool: Read Tool: Grep

$ pandoc -f markdown -t html off.md
<div class="Tool">
<blockquote>
<p><strong>Tool: Read</strong> <strong>Tool: Grep</strong></p>
</blockquote>
</div>
```

Control, the same content with a `>` separator between the two lines, renders as two paragraphs correctly. The `off` tier exists precisely to give "the audit trail of what ran" ([transcript_to_md.clj:402](../src/transcript_to_md.clj#L402)); every multi-tool message renders that trail as a single unreadable line.

This is the finding that most justifies the instrument discipline in `CLAUDE.md`. The emitted text looks correct in a terminal. Only the renderer disagrees.

### 3. The same missing separator merges `Tool Result` into the next `Tool` at the default verbosity

Same root as #2 and one line away, but it is worth stating separately because the blast radius is different: this one is on the **default** path.

The `mapcat` at [render.clj:186-193](../src/render.clj#L186-L193) concatenates `use-lines ++ [">"] ++ [result-line]` per tool use with nothing between uses. Verified at `:full`:

```text
> **Tool Result: Read**
> **Tool: Grep**
```

Adjacent lines, one paragraph, same pandoc merge as #2. This is **pre-existing** — not introduced by this branch — but it is inside a function the branch rewrites, and it affects every multi-tool message in every transcript the tool has produced to date. Fixing #2 without fixing this leaves the default output wrong.

### 4. `--date-format` accepts patterns that cannot be filenames — raw crash on Windows

`validate-date-format` ([transcript_to_md.clj:480](../src/transcript_to_md.clj#L480)) checks that the pattern compiles and that it formats to non-empty text. It never checks that the *rendered segment* is a legal filename.

**Verified:**

```text
$ transcript-to-md --date-format "yyyy-MM-dd HH:mm" --flat session.jsonl out
----- Error ---------------------------------------------------
Type:     java.nio.file.InvalidPathException
Message:  Illegal char <:> at index 13: 2026-06-15 23:11_review-…_38dca7d1.md
Location: src\transcript_to_md.clj:167:7
```

`HH:mm` is the most natural way to write a time, and the help text at [transcript_to_md.clj:360](../src/transcript_to_md.clj#L360) quietly steers around it with `yyyy-MM-dd_HH-mm` without saying why. `CLAUDE.md` fixes the environment as "Native Windows. No WSL," so this is the primary platform rather than an edge case. The validator's stated purpose is to report "a clear error rather than letting an IllegalArgumentException surface as a raw stack trace" — it does that for the pattern and not for the result.

### 5. A `--date-format` containing a separator silently defeats `--flat`

Same root as #4, different consequence, so it is listed separately: this one does not crash, it silently violates a documented contract.

```text
$ transcript-to-md --date-format "yyyy/MM/dd" --flat session.jsonl dfslash
wrote dfslash\2026\06\15_review-…_38dca7d1.md
```

The timestamp segment is interpolated straight into the filename at [transcript_to_md.clj:165](../src/transcript_to_md.clj#L165), `fs/path` treats `/` as a separator, and `fs/create-dirs` builds the tree. The user explicitly asked for flat output and got a three-level tree, with no error. This contradicts both the docstring ("`flat?` true, the YYYY/MM segments are omitted") and the help text ("Every file is written directly under `<out-dir>`"). Two flags shipped in the same branch cancel each other silently.

### 6. The new default timestamp defeats the collision detection shipped beside it

`default-timestamp-pattern` ([transcript_to_md.clj:113](../src/transcript_to_md.clj#L113)) changes the filename from `YYYY-MM-DD_slug_uuid.md` to `YYYY-MM-DD-HHMMSSZ_slug_uuid.md`. Every transcript converted before this branch is at the old path, so `fs/exists?` returns false, no `:error` plan is produced, and the collision machinery never engages.

**Verified** — the existing archive uses the pre-branch shape:

```text
$ ls references/markdown/
2026-06-20_rediscovering-currying-in-ocaml_20bbd553.md
```

With a previously-converted file on disk in the old format, re-running the tool produces a second file for the same conversation:

```text
$ transcript-to-md session.jsonl tree
wrote tree\2026\06\2026-06-15-231134Z_review-…-chapter_38dca7d1.md

$ ls tree/2026/06/
2026-06-15-231134Z_review-…-chapter_38dca7d1.md    <- new
2026-06-15_review-…-chapter_38dca7d1.md            <- pre-existing, undetected
```

The help text promises "the tool never silently overwrites or silently skips a file that already exists." It does neither — it silently **duplicates**, which the collision vocabulary has no word for. Batch 1 of the previous fix plan built the whole plan/execute split to guarantee an all-or-nothing run against a populated tree; that guarantee is void for any tree populated before this branch.

This is a migration question, not only a code question, and it is the finding most likely to need the operator's judgment rather than a mechanical fix.

### 7. An unparseable `created-at` now aborts the entire run — a regression from `subs`

The branch replaces `(subs created-at 0 10)` with `Instant/parse` ([transcript_to_md.clj:132](../src/transcript_to_md.clj#L132) and [:142](../src/transcript_to_md.clj#L142)). `conversation-has-timestamp?` ([transcript_to_md.clj:177](../src/transcript_to_md.clj#L177)) only tests `(some? …)`, so an unparseable-but-present timestamp passes the filter and throws downstream.

**Verified** at function level with `:created-at "2026-06-15 23:11:34"` (space separator, no `Z`):

```text
bad created-at: THROWS DateTimeParseException
```

The old `subs` produced `"2026-06-15"` and converted successfully. So an input that previously worked now aborts the whole run with a raw stack trace — including every well-formed conversation in the same export. The old contract was total for any string of at least ten characters; the new one is partial, and the skip-with-warning path that exists for *missing* timestamps has no counterpart for *malformed* ones.

Marked as a genuine regression rather than a latent bug, though I could not produce a real export exhibiting it — both adapters emit ISO-8601 with `Z` today. The exposure is to hand-edited fixtures and to any future export format change.

### 8. `--truncate-lines abc` dies inside the parser with a raw stack trace

```text
$ transcript-to-md --truncate-lines abc session.jsonl
Type:     clojure.lang.ExceptionInfo
Message:  Coerce failure: cannot transform input "abc" to long
Data:     {:spec nil, :type :org.babashka/cli, :cause :coerce, …}
```

`resolve-render-opts` ([transcript_to_md.clj:521](../src/transcript_to_md.clj#L521)) rejects `<= 0` with a clean message — the Batch 2 fix from the previous review — but a typo'd value never reaches it, because `:coerce :long` in `cli-spec` ([transcript_to_md.clj:456](../src/transcript_to_md.clj#L456)) throws first. The same class hits `--tool-verbosity` given with no value: `Coerce failure: cannot transform (implicit) true to keyword`.

The tool's error-reporting is careful everywhere it owns the check and raw everywhere `babashka.cli` owns it. `:error-fn` in the spec, or a `try` around `parse-args`, would make the boundary consistent.

### 9. Tool inputs whose value is `false` are silently dropped

The filter at [render.clj:150](../src/render.clj#L150) is `(and v (not= v ""))`. In Clojure `false` is falsy and `0` is not, so numeric zero survives and booleans do not.

**Verified:**

```clojure
(render/render-tool-use-entry
  {:name "AskUserQuestion" :input {:multiSelect false :count 0 :header "Pick"}}
  {:tool-verbosity :full})
;; => "> **Tool: AskUserQuestion**\n>\n> - count: 0\n> - header: Pick"
```

`multiSelect` is gone. Real tools carry `false` inputs — `AskUserQuestion`'s `multiSelect`, `Edit`'s `replace_all` — so this loses data from the audit trail. The docstring at [render.clj:132-133](../src/render.clj#L132-L133) claims only "nil or blank" values are omitted; `false` is neither, so the code and its documentation disagree. `(and (some? v) (not= v ""))` fixes it.

Pre-existing rather than introduced, but inside a function this branch rewrites.

### 10. Duplicate output paths within one run are not detected — PLAUSIBLE

`colliding-plans` ([transcript_to_md.clj:595](../src/transcript_to_md.clj#L595)) filters on `:action :error`, which `resolve-write-action` derives purely from `fs/exists?` at plan time. Two conversations computing the same path both see a free path, both resolve to `:write`, and the second clobbers the first — under the default policy whose documented promise is that it never silently overwrites.

**Marked PLAUSIBLE, and the probe is why.** A coarse `--date-format` collapses the only high-entropy-per-day component, so I ran the 07-day ZIP with `--date-format yyyy`: 12 `wrote` lines, 12 files on disk. The eight-hex-character short-uuid still disambiguates. I could not provoke the failure from real fixtures, so the finding stands on construction rather than observation, and it is recorded as such.

The plan/execute split exists to make the run all-or-nothing; a `(frequencies (map :path plans))` check would close the last hole in that guarantee cheaply.

### 11. `execute-planned-write`'s `case` has no default clause — PLAUSIBLE

[transcript_to_md.clj:252](../src/transcript_to_md.clj#L252) covers `:skip` and `:write` but not `:error`, which `resolve-write-action` can return. Currently unreachable: `-main` routes `:error` plans to `report-collisions-and-exit` first. The invariant lives in a comment rather than in the code.

Listed because the failure mode is bad out of proportion to its likelihood: any future reordering in `-main` turns it into `IllegalArgumentException: No matching clause: :error` *mid-run*, after some files are written — precisely the half-updated tree the plan/execute split was built to prevent. A `:error` branch that throws with a named message would make the invariant self-enforcing.

### 12. Each conversation parses its timestamp twice and builds three throwaway formatters

`conversation-output-path` calls `format-timestamp` (one `Instant/parse`, one `DateTimeFormatter/ofPattern`) and then `timestamp->year-month` ([transcript_to_md.clj:137-144](../src/transcript_to_md.clj#L137-L144)), which parses the *same string* into an Instant again and builds two more formatters for `"yyyy"` and `"MM"`. `validate-date-format` builds a fourth and discards it.

`DateTimeFormatter/ofPattern` compiles the pattern on each call, and the instances are immutable and thread-safe — holding them in a `def` is the standard idiom. For a 90-day export this is hundreds of redundant compilations plus a redundant parse per file. Parse the Instant once and pass it to both helpers.

Not a correctness issue and not currently a felt cost; recorded because the fix is small and the current shape reads as if the formatter were cheap.

### 13. `reject-unparsed-args`' docstring states a mechanism its own second sentence walks back

[transcript_to_md.clj:532-534](../src/transcript_to_md.clj#L532-L534) opens:

> `babashka.cli/parse-args` scans flags until the first non-flag token, which switches it into positional mode permanently: every later token lands in `:args` verbatim, flags included.

Read alone, that is falsified by probe — `["in.zip" "out" "--flat" "--date-format" "P"]` returns `:opts {:flat true, :date-format "P"}`, so trailing flags parse and "every later token" is wrong.

**This is the weakest finding here and I am flagging my own confidence in it.** The next sentence supplies the missing precondition ("because flag-scanning had not yet been switched off"), and read together the passage's operative rule is correct and matches all five of my probes. This is a legibility issue — a first sentence that does not survive being quoted alone — not a false claim. It earns a mention only because this exact passage is the subject of a four-pass correction history, and the next reader debugging Finding 1 will quote it alone.

### 14. `truncate-value-lines`' docstring describes a contract the caller does not follow

[render.clj:85-87](../src/render.clj#L85-L87) states that "callers pass the marker already formatted to their own indentation via marker-fn." The only caller does the opposite: `render-input-pair`'s `marker-fn` returns a bare `... (N more lines truncated)`, and the caller then maps `(str ">       " %)` over all lines *including* the marker at [render.clj:123](../src/render.clj#L123).

Output is correct today. A second caller following the docstring would double-indent its marker.

### 15. `:tool-verbosity :truncated` with no `:truncate-lines` silently renders at full verbosity

**Verified:**

```clojure
(render/render-tool-use-entry {:name "W" :input {:content "a\nb\nc\nd\ne"}}
                              {:tool-verbosity :truncated})
;; => all five lines, untruncated
```

`(when (= tool-verbosity :truncated) truncate-lines)` at [render.clj:148](../src/render.clj#L148) yields nil, and `truncate-value-lines` reads nil as "no truncation." Unreachable from the CLI, since `resolve-render-opts` always injects `default-truncate-lines`. But `render-conversation` is documented as a public entry point whose render-opts keys are listed without marking `:truncate-lines` as required when `:tool-verbosity` is `:truncated`, so the tier silently no-ops for a library caller. Defaulting inside `render.clj` would make the two keys independent.


## What I Got Wrong

Recorded per the standing discipline, since a review that reports only its surviving claims hides its own error rate.

**Hypothesis: trailing flags do not parse.** I read `reject-unparsed-args`' docstring, saw "switches it into positional mode permanently," noticed the USAGE text one screen away promising "flags may lead or trail," and concluded the two contradicted — with USAGE being wrong, since a docstring describing parser internals seemed the more authoritative of the two.

The probe falsified it immediately: `["in.zip" "out" "--flat" "--date-format" "P"]` parses correctly, USAGE is right, and the docstring's second sentence already said so. Had I written the finding from the reading, I would have filed a confident, well-argued, wrong claim about this exact parser rule — the fifth in a row on the same passage, arrived at by the same mechanism as the previous four, in a file whose `CLAUDE.md` warns about it in bold.

The thing that caught it was cheap and mechanical: probing before writing, not thinking harder before writing. The residue is Finding 13, which is what remains of the hypothesis after the probe cut it down to its true size — a legibility nit rather than a defect.


## Cross-Pollination Note

Three notes for the write-back, one of which is new to this pass.

**1. Pass 5 exists, and awareness did not prevent it.** The snapshot records four passes on the `babashka.cli` rule, plus a fifth instance in the write-up of the failure. Finding 1 is the next one — and it is the most instructive of the series, because it is the first where *the fix itself* carries the defect forward.

The snapshot's diagnosis of Pass 4 was:

> It varied the probes — along the axis the *previous* failure had used (the leader), not the axis its own claim depended on (the flag type). Knowing the pattern is not the same as knowing which factor your current claim rests on.

Pass 5 is that sentence again, one axis over. Batch 3's behavioral check varied flag *type* — the axis Pass 4 burned on — and that axis is now genuinely closed; both valued and boolean flags are rejected at two leftovers. It never varied leftover *count*, which is the axis its own guard rested on. The check set was inherited from the previous failure rather than derived from the current claim.

This is worth the guide's attention because it shows the failure is not fixed by *knowing about* it, and not fixed by *varying probes* either. Pass 4 was told to vary and did. Pass 5's plan named the hazard in its own text and still shipped it. What distinguishes the passes that failed from this one is not care, awareness, or effort — it is whether the probe set was derived from the claim's own dependency or inherited from the last thing that went wrong. **Vary the axis your claim rests on, which is rarely the axis that burned you last time.**

**2. A settled contract can be complete and still have a hole.** Batch 3 settled "reject every leftover token, not just flag-shaped ones. … One rule: anything past the second positional is an error," and explicitly reasoned its way out of branching on token shape. The implementation honors that rule exactly. The rule is correct for positions three and beyond and simply silent about position two — where shape is the *only* available signal.

The failure was not a coding error, a review miss, or an unvaried probe. It was a specification whose scope was narrower than the problem, written in the confident voice of a settled decision ("**Settled 2026-07-15**"). For an operator working the don't-read-the-code stance, this is a distinct hazard from the ones already catalogued: the artifacts that direct the work carry the same overgeneralization risk as the claims about the code, and a decision marked *settled* is the least likely thing to be re-probed. The bisection discipline needs to point at the plan, not only at the code.

**3. Check your instrument — Finding 2 is the clean instance.** `CLAUDE.md` says to suspect the check before rewriting the code, citing a `grep -c "^Table"` that could never match. Finding 2 is the same shape with the polarity reversed: the emitted text looks right in a terminal, and reading it is what makes it look right. Only pandoc disagrees. A rendering layer with no oracle (see [20260622T0329Z-rendering-layer-has-no-oracle.md](20260622T0329Z-rendering-layer-has-no-oracle.md)) means every Markdown-structure claim is eyeball-verified by default, and eyeballs read the source text, not the rendered output. Piping one representative block through `pandoc -t plain` is a ten-second oracle for the class of defect eyeballing structurally cannot see. That gap is where `--tool-verbosity off` shipped.
