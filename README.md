---
title: claude-transcript
date: 2026-06-20
---

<!-- SPDX-License-Identifier: MIT -->

## What This Is

Claude Code sessions and Claude.ai chat exports are hard to read, search, or archive in their native form (JSONL, or a ZIP of a `conversations.json`). This tool converts either into a single, human-readable Pandoc Markdown file per conversation — something you can read in a text editor, diff, grep, or drop into your own notes.

A Babashka command-line tool that converts Claude conversation exports to Pandoc Markdown. It accepts three input forms across two adapters:

- **Code sessions:** Claude Code `.jsonl` session files from `~/.claude/projects/<slug>/<session-uuid>.jsonl`
- **Chat exports:** Claude.ai conversation exports, either as the downloaded `.zip` or as the `conversations.json` extracted from it

Both formats are normalized to a common internal shape, threaded into conversation order via parent-UUID chains, and rendered to Pandoc Markdown with YAML front matter.

## Output Format

Each conversation becomes one `.md` file under `YYYY/MM/<timestamp>_<slug>_<short-uuid>.md` by default. Pass `--flat` to skip the `YYYY/MM/` nesting and write directly under the output directory instead.

The `<timestamp>` defaults to UTC in the form `2026-06-18-174634Z` (`yyyy-MM-dd-HHmmss` with a trailing `Z` marking UTC). UTC is deliberate: it makes the filename a pure function of the conversation, identical regardless of the timezone or clock of the machine doing the conversion. Seconds are included so two sessions started in the same minute sort unambiguously. Pass `--date-format PATTERN` to override just the timestamp segment with a [`java.time.format.DateTimeFormatter`](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/time/format/DateTimeFormatter.html) pattern (formatted in UTC); the `YYYY/MM/` nesting always tracks the same instant regardless. A custom pattern is used verbatim with no appended `Z`.

The document structure is:

```markdown
---
title: <conversation title>
date: <YYYY-MM-DD>
created-at: <ISO 8601>
updated-at: <ISO 8601>
uuid: <conversation uuid>
---


## Summary

### Conversation Overview

> <summary text>

## Messages

### Human — <ISO 8601 timestamp>

<message text>

#### Assistant — <ISO 8601 timestamp>

::: Tool
> **Tool: <tool-name>**
> 
> - <key input field>: <value>
> 
> **Tool Result: <tool-name>**
:::

<assistant prose>
```

No sample input or output ships with this repository — real Claude conversation exports are personal content, and this project does not maintain a sanitized or synthetic fixture. To try the tool or develop it further, supply your own: a Claude Code session JSONL (from `~/.claude/projects/<slug>/<session-uuid>.jsonl`) or a Claude.ai export ZIP, placed anywhere under `reference/private/` — that directory is gitignored (see `**/private/` in `.gitignore`), so anything placed there stays local.

## How the Parts Fit

```text
bb.edn                    # Puts src/ on the classpath so namespaces resolve
                          #   from any working directory
transcript-to-md          # Launcher for Linux/macOS (POSIX sh, executable)
transcript-to-md.cmd      # Launcher for Windows
src/
├── transcript_to_md.clj  # Entry point; dispatches on input type
├── parse_code_jsonl.clj  # Parses Code JSONL → common shape
├── parse_chat_json.clj   # Parses Chat conversations.json → common shape
├── thread.clj            # Parent-map threading and linearization (shared)
└── render.clj            # Pandoc Markdown renderer
```

The two adapters normalize fields to a common shape. `thread.clj` handles conversation ordering for both. `render.clj` handles output formatting.

## Getting the Tool

Clone the repository:

```sh
git clone git@github.com:tuirgin/claude-transcript.git
```

There is no build or install step — the tool runs directly from the cloned working tree via Babashka. See [Deployment](#deployment) below for putting it on your `PATH`.

## Requirements

[Babashka](https://github.com/babashka/babashka) is the only dependency. Install it and verify with `bb --version`:

- **Windows:** `scoop install babashka`
- **macOS:** `brew install borkdude/brew/babashka`
- **Linux:** `bash <(curl -s https://raw.githubusercontent.com/babashka/babashka/master/install)`

### Editor tooling (optional)

Babashka is the only requirement to *run* the tool. The repo also carries a `package.json` whose sole purpose is editor tooling: the [`@cspell/dict-clojure`](https://www.npmjs.com/package/@cspell/dict-clojure) dictionary, so the Code Spell Checker extension stops flagging ordinary Clojure vocabulary (`defn`, `doseq`, `ns`, and so on) in the `src/` modules. It is not part of the tool and is not needed to convert transcripts.

If you use Visual Studio Code with the Code Spell Checker extension and want the dictionary, run:

```sh
npm install
```

The `node_modules/` directory and `package-lock.json` are gitignored; `package.json` and the `cSpell.import` entry in `.vscode/settings.json` are committed so the configuration is reproducible. Reload the editor window after installing.

## Usage

The tool takes a positional input path and an optional output directory; it detects the input type from the file extension (`.zip`/`.json` → Chat, `.jsonl` → Code). Output defaults to `./output` if no directory is given.

Run with no arguments, `-h`, or `--help` for the full usage documentation, including the output folder structure described below. Point the output directory at your **top-level** transcripts folder — the one that should contain the year folders — not at a per-file or per-month location. The tool creates the `YYYY/MM/` structure underneath it and merges new conversations into the existing tree.

Pass `--flat` to disable that nesting and write every file directly under the output directory — useful if you'd rather impose your own organization on the output than adopt the tool's dated subtree. Pass `--date-format PATTERN` to change the filename timestamp format (see the Output Format section above).

Flags may lead or trail, but do not split them across a positional argument: `transcript-to-md --flat --date-format P <input> <out-dir>` and `transcript-to-md <input> <out-dir> --flat --date-format P` both parse. Splitting them — a leading flag, then a positional, then another flag — is rejected with an error naming the offending flag, as is any argument past the second positional.

### Collisions and dry runs

If any conversation's computed output path already exists, the tool refuses the whole run by default — it prints an error naming every colliding path and exits without writing anything, rather than silently overwriting or silently skipping. All collisions are reported at once, so a single run tells you everything there is to resolve. The refusal is all-or-nothing by design: the tool does not write a partial run and leave the output tree half-updated.

Pass `--overwrite` to replace existing files, or `--skip-existing` to leave them alone and write only the conversations that are new; the two are mutually exclusive. Because a re-exported ZIP contains conversations you have already converted, one of these two flags is what you want for the incremental merge described above — the default policy is aimed at the case where a collision is a surprise worth stopping for.

Pass `--dry-run` to report what would happen — write, overwrite, or skip — for every conversation without touching the filesystem. Under the default policy it marks each colliding path as one that would fail the run, previewing every conversation before exiting non-zero. Combine it with `--overwrite` or `--skip-existing` to preview how that policy would resolve before committing to it.

### Tool verbosity

Each assistant tool call is rendered inside a `::: Tool :::` fenced div. `--tool-verbosity` controls how much of each call appears:

- `full` (default): the tool name and all of its inputs, with multi-line values (a Write's file content, a large Edit) rendered whole.
- `truncated`: the tool name and inputs, but multi-line values are capped at `--truncate-lines` lines (default 20) with a marker noting how many were dropped. Single-line inputs are shown whole however long they are — the cap counts lines, and a single-line value is always within it; cutting mid-string would turn a long path or command into something that reads as a shorter valid one. Reach for `off` when you want bounded output rather than a line cap.
- `off`: only the tool names, preserving the audit trail of what ran without the inputs or result lines.

The default is `full`, matching the tool's behavior before this switch existed. The tiers only ever reduce what is shown, never add to it.

### Deployment

There is one launcher per platform, both in the repo root:

- **Linux/macOS:** `transcript-to-md` — a POSIX `sh` script (executable, no file extension)
- **Windows:** `transcript-to-md.cmd`

The deployment rule is the same everywhere: **put the repo root on your `PATH`.** Each launcher resolves `bb.edn` and the entry-point script relative to its own location, not your current directory, so once the repo root is on `PATH` you can invoke the tool by name from anywhere — and convert a download in place:

```sh
# Linux/macOS (the .cmd is invoked the same way on Windows, with or without
# the .cmd suffix)
transcript-to-md ~/Downloads/<export>.zip ~/Documents/transcripts/
```

To put the repo root on `PATH`:

- **Linux/macOS:** add `export PATH="/path/to/claude-transcript:$PATH"` to your shell profile (`~/.bashrc`, `~/.zshrc`).
- **Windows:** add the repo root directory to your user `PATH` environment variable.

### Running directly with `bb`

The launchers exist because plain `bb src/transcript_to_md.clj` only works from the repo root: `bb` looks for `bb.edn` in the current directory and does not search parent directories. From the repo root it works without a launcher:

```sh
# Convert a Code session JSONL
bb src/transcript_to_md.clj ~/.claude/projects/<slug>/<session>.jsonl output/

# Convert a Chat export ZIP (real exports are gitignored under reference/private/)
bb src/transcript_to_md.clj reference/private/claude-exports/07-days/<export>.zip output/
```

(See `workflow/reports/reviews/20260621T0432Z-running-observations.md` for the deployability bug the launchers and `bb.edn` resolved.)

## Security and Privacy

This tool processes Claude conversation exports, which can contain anything you have ever discussed with Claude — personal, professional, or otherwise sensitive content. The tool itself does not transmit data anywhere; it reads local input files and writes local Markdown output. But the output is a faithful copy of that content in a more readable form, so treat converted transcripts with the same care as the exports they came from. Where you store, share, or commit the resulting Markdown is your responsibility.

## Project Status

The tool is feature-complete for its intended use and is now in ordinary maintenance. See `CLAUDE.md` for the project's standing conventions and operating rules.

Since the initial build, the `switches` branch added the five command-line switches documented above — `--flat`, `--date-format`, `--dry-run` with its collision policy (`--overwrite` / `--skip-existing`), and `--tool-verbosity` with `--truncate-lines` — on a `babashka.cli` parsing foundation. A code review of that branch (`workflow/reports/reviews/20260715T1745Z-switches-code-review.md`) found five defects, all since fixed and re-verified: a dry run aborted on the first collision instead of previewing every conversation, a real run aborted mid-stream leaving a partial write, `--truncate-lines` and an empty `--date-format` went unvalidated, and a flag split across the positional arguments was silently swallowed. The archived plans for that work are under `workflow/plans/completed/`.

The review is also the record of a methodological finding worth more than the switches themselves: one parser rule was described confidently and wrongly four times in a row, each time from a real trace, before anyone varied the right input. That account is `inquiry/20260715T1825Z-behavioral-claims-need-bisection.md`, and the rule it produced is now a standing instruction in `CLAUDE.md`.

## License

MIT — see [LICENSE](LICENSE).
