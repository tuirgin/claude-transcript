---
title: CLI Help Text and Cross-Platform Launcher Deployment
date: 2026-06-21 20:10 UTC
---


Two related gaps surfaced while making the tool usable by someone other than
its author: the command-line interface had no help, and deployment was
documented for Windows only — and incoherently. A third, meta finding surfaced
about the `reviews/` folder itself. All three are recorded here.

## Finding 1 — No `-h`/`--help`; usage shown only on the empty-args path

The tool printed a one-line usage string, and only when invoked with no
arguments at all. `-h` and `--help` were treated as an input path and fell
through to the "Unknown file type" branch.

This matters more than usual because the output is opinionated and not
self-evident: the tool does not write files flat into the directory it is
pointed at — it builds a `YYYY/MM/` subtree and derives each filename from the
conversation's timestamp, title, and UUID. A user who expects flat output will
point at the wrong location (a per-month or per-file path) and get a structure
they did not intend, nested one level too deep. The correct-usage contract has
to be discoverable from the tool, not only from the README.

### Resolution

- Added a `usage-text` constant holding the full help: usage lines, input
  detection by extension, and an explicit OUTPUT section with a rendered
  `YYYY/MM/` tree and a `<- point here` marker on the top-level folder.
- No arguments, `-h`, and `--help` all print the same text. The bodies are
  byte-identical (verified by `diff`).
- Exit codes distinguish intent: `-h`/`--help` exit 0 (help was requested);
  no-args exits 1 (invocation error with the same body).

### Verification

```txt
$ bb src/transcript_to_md.clj -h     > /tmp/h.txt    ; echo $?   # 0
$ bb src/transcript_to_md.clj --help > /tmp/help.txt ; echo $?   # 0
$ diff /tmp/h.txt /tmp/help.txt                                  # identical
$ bb src/transcript_to_md.clj        > /tmp/none.txt ; echo $?   # 1
$ diff /tmp/none.txt /tmp/h.txt                                  # body identical
```

## Finding 2 — Deployment was Windows-only, and the docs were incoherent

The repo shipped `transcript-to-md.cmd` (Windows) but no POSIX launcher, so
Linux/macOS users had no by-name invocation at all. The README compounded this:

- It told the reader to "put this directory on your PATH" without naming which
  directory.
- Its `sh` example invoked `transcript-to-md` — a launcher that did not exist.
  The only real artifacts were `transcript_to_md.clj` (a `.clj`, not on PATH as
  a bare name) and `transcript-to-md.cmd` (Windows).
- It implied an asymmetry — Windows puts the repo root on PATH, *nix puts
  `src/` — that was never real, only under-documented.

### Resolution

- Added `transcript-to-md`: a POSIX `sh` launcher (executable, no extension —
  the *nix tradition), an exact functional mirror of the `.cmd`. Both resolve
  `bb.edn` and the entry script relative to the launcher's own location
  (`dirname $0` / `%~dp0`), not the caller's working directory.
- The deployment rule is now uniform across all three platforms: **put the repo
  root on PATH.** README states this once, names both launchers, and gives
  per-platform Babashka install commands and PATH instructions.
- README split into "Deployment" (the launchers, the deployable form) and
  "Running directly with `bb`" (repo-root-only, for development).

### Subtlety — line endings on the POSIX launcher

A shell script with CRLF endings fails on *nix: the kernel reads the shebang as
`#!/usr/bin/env sh\r` and cannot find that interpreter. The existing
`.gitattributes` had `* text=auto`, which on a Windows working tree would have
checked the launcher out as CRLF and committed it that way. Pinned the launcher
to `eol=lf` and the `.cmd` to `eol=crlf` in `.gitattributes`; confirmed the
committed blob has zero carriage-return bytes and mode `100755`.

### Verification

```txt
# from the repo root and from a foreign directory, the launcher self-resolves:
$ sh ./transcript-to-md --help | head -3        # prints help, exit 0
$ cd /tmp && sh <repo>/transcript-to-md -h      # prints help, exit 0
$ git show :transcript-to-md | grep -c $'\r'     # 0  (clean LF)
$ git ls-files -s transcript-to-md               # 100755  (executable)
```

## Finding 3 (meta) — The `reviews/` folder had no order and no time of day

The reviews could only be ordered by reading the embedded step labels
("step-2", "step-5"), and not every entry carried one. The internal `date:`
header was a bare date with no time, so two reviews from the same day had no
recorded order at all.

This has since been addressed by the UTC-datestamped filename convention
(`YYYYMMddTHHMMZ-<slug>.md`), which sorts chronologically by name and records
time of day to the minute. This entry follows that convention and additionally
carries a UTC timestamp in its `date:` header rather than a bare date, so the
front matter no longer loses the time the filename preserves.

The rename also broke every reference to these files by their old, un-dated
names (for example `reviews/final-diff-gate.md`,
`reviews/running-observations.md`). All live references were updated to the
dated filenames in the same sweep — across `CLAUDE.md`, `README.md`, `bb.edn`,
`plans/current.md`, the `transcript_to_md.clj` docstring, and the
`dont-read-the-code-writeback` snapshot. The snapshot's logic and findings are
frozen, but a reference that no longer resolves is a correctness defect, not a
finding, so it was corrected too.
