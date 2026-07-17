#!/usr/bin/env bb

(ns transcript-to-md
  "Entry point: convert a Claude export (ZIP or conversations.json) or Code
  JSONL file to Pandoc Markdown. Writes one .md file per conversation into
  YYYY/MM/ subfolders under the output directory.

  Usage:
    bb src/transcript_to_md.clj <path> [<out-dir>]

  <path> may be:
    - A Claude.ai export ZIP file  (.zip)  → Chat adapter
    - A conversations.json file    (.json) → Chat adapter
    - A Code session JSONL file    (.jsonl) → Code adapter

  <out-dir> defaults to ./output if not supplied.

  This namespace pulls in its four siblings (thread, parse-code-jsonl,
  parse-chat-json, render) through :require below. That works from any current
  working directory because bb.edn at the project root puts `src` on the
  classpath; see bb.edn for the full rationale. (Earlier this used
  `(load-file \"src/thread.clj\")`, which resolved relative to the CWD and so
  only ran from the repo root — the deployability bug recorded in
  workflow/reports/reviews/20260621T0432Z-running-observations.md.)"
  (:require [babashka.cli :as cli]
            [babashka.fs :as fs]
            [clojure.string :as str]
            [thread]
            [parse-code-jsonl]
            [parse-chat-json]
            [render])
  (:import [java.time Instant ZoneOffset]
           [java.time.format DateTimeFormatter DateTimeParseException]))

(defn thread-conversation
  "Thread a conversation's :messages through the shared core and return the
  conversation with :messages replaced by the linearized sequence."
  [conversation]
  (update conversation :messages thread/thread-records))

(defn process-chat-source
  "Parse and thread all conversations from a Chat export source (ZIP or JSON)."
  [path]
  (let [raw-conversations (if (str/ends-with? path ".zip")
                            (parse-chat-json/parse-conversations-zip path)
                            (parse-chat-json/parse-conversations-json path))]
    (map #(assoc (thread-conversation %) :source "claude-chat") raw-conversations)))

(defn process-code-source
  "Parse and thread the single conversation from a Code JSONL file.

  The session id is the JSONL filename stem (Claude Code names each session
  file <session-uuid>.jsonl), so :id is reproducible across runs and yields a
  meaningful short-uuid in the output filename. The title is the session's
  latest ai-title, falling back to the filename stem when the harness recorded
  no title."
  [path]
  (let [{:keys [records title provenance]} (parse-code-jsonl/parse-session-file path)
        threaded   (thread/thread-records records)
        session-id (fs/strip-ext (fs/file-name path))
        title      (or title session-id)]
    [(merge {:id         session-id
             :title      title
             :created-at (:timestamp (first threaded))
             :updated-at (:timestamp (last threaded))
             :summary    nil
             :source     "claude-code"
             :messages   threaded}
            provenance)]))

;; ---------------------------------------------------------------------------
;; Output path construction
;; ---------------------------------------------------------------------------

(defn slugify
  "Convert a title string to a URL-friendly slug: lowercase, runs of
  non-alphanumeric characters collapsed to a single hyphen, leading/trailing
  hyphens stripped."
  [title]
  (-> title
      str/lower-case
      (str/replace #"[^a-z0-9]+" "-")
      (str/replace #"^-|-$" "")))

(defn short-uuid
  "Return up to the first 8 hex characters of a UUID string (no dashes).

  Uses take rather than subs so a string shorter than 8 characters (e.g. a
  non-UUID filename stem) is returned unchanged rather than throwing."
  [uuid-str]
  (->> (str/replace uuid-str "-" "")
       (take 8)
       (apply str)))

;; ---------------------------------------------------------------------------
;; Timestamp formatting
;;
;; Both source adapters carry :created-at as an ISO 8601 string ending in Z:
;; the Code adapter emits milliseconds (2026-06-18T17:46:34.928Z), the Chat
;; adapter microseconds (2026-06-20T18:12:49.485790Z). java.time.Instant/parse
;; accepts either fractional precision, and an Instant is inherently UTC — so
;; parsing to an Instant and formatting through a UTC-zoned DateTimeFormatter
;; makes the filename a pure function of the transcript's content, independent
;; of the timezone or clock of the machine doing the conversion.
;; ---------------------------------------------------------------------------

(def default-timestamp-pattern
  "The default filename timestamp: readable date hyphens, compact time with
  seconds. Seconds are included so two sessions started in the same minute
  cannot collide or sort ambiguously. The trailing Z is appended as a literal
  UTC marker (see format-timestamp) rather than being part of the pattern,
  keeping it distinct from the X/z/O zone-offset specifiers."
  "yyyy-MM-dd-HHmmss")

(defn utc-formatter
  "Build a UTC-zoned DateTimeFormatter from a java.time pattern string.

  Zoning to UTC is what lets the formatter render an Instant directly. An
  invalid pattern raises IllegalArgumentException here, at construction time,
  which the caller catches to report a clear error rather than a stack trace.

  Used directly (rather than through a namespace-level def) wherever the
  pattern is not known until runtime — a user-supplied --date-format, or the
  probe format in validate-date-format. The three fixed patterns this
  namespace always uses (the default timestamp, year, and month) are each
  built once below instead, since there is nothing to gain from rebuilding an
  unchanging DateTimeFormatter on every conversation."
  [pattern]
  (.withZone (DateTimeFormatter/ofPattern pattern) ZoneOffset/UTC))

(def default-timestamp-formatter
  "UTC-zoned formatter for default-timestamp-pattern, built once at namespace
  load rather than per call."
  (utc-formatter default-timestamp-pattern))

(def year-formatter
  "UTC-zoned formatter for the four-digit year path segment."
  (utc-formatter "yyyy"))

(def month-formatter
  "UTC-zoned formatter for the zero-padded month path segment."
  (utc-formatter "MM"))

(defn format-timestamp
  "Format a parsed Instant as a filename timestamp segment.

  When formatter is nil the default pattern is used and a literal Z is
  appended to mark the value as UTC. A caller-supplied formatter (built once
  by validate-date-format from the --date-format pattern) is used verbatim
  with no appended Z — the user controls the whole segment, including whether
  and how to indicate the zone. Takes an already-built formatter rather than
  the raw pattern string so the same DateTimeFormatter is not rebuilt from an
  unchanging pattern on every conversation. Takes an already-parsed Instant
  rather than the raw :created-at string for the same reason — see
  conversation-output-path, which parses once and shares the result with
  timestamp->year-month."
  [instant formatter]
  (if formatter
    (.format formatter instant)
    (str (.format default-timestamp-formatter instant) "Z")))

(defn timestamp->year-month
  "Return the [year month] path segments for a parsed Instant, as zero-padded
  UTC strings (\"2026\" \"06\"). Used only for the default nested YYYY/MM/
  layout; --flat omits these entirely. Takes an Instant rather than the raw
  :created-at string for the same reason as format-timestamp: the caller
  parses once and passes the same Instant to both."
  [instant]
  [(.format year-formatter instant)
   (.format month-formatter instant)])

(defn conversation-output-path
  "Return the output file path for a conversation under out-dir.

  Default path shape: <out-dir>/YYYY/MM/<timestamp>_<slug>_<short-uuid>.md
  When flat? is true, the YYYY/MM segments are omitted and the filename is
  written directly under out-dir: <out-dir>/<timestamp>_<slug>_<short-uuid>.md

  <timestamp> defaults to the UTC value 2026-06-18-174634Z; a non-nil
  formatter (built by validate-date-format from a --date-format pattern)
  overrides just that segment. The YYYY/MM directory segments always derive
  from the same UTC instant regardless of formatter, so the nesting stays
  stable even under a custom filename format.

  Takes instant already parsed rather than parsing conversation's :created-at
  itself, so a run parses each conversation's timestamp exactly once — see
  conversation-timestamp, which callers must use to derive instant and to
  confirm it is non-nil before calling."
  [out-dir conversation instant flat? formatter]
  (let [timestamp-segment (format-timestamp instant formatter)
        slug              (slugify (:title conversation))
        uid               (short-uuid (:id conversation))
        filename          (str timestamp-segment "_" slug "_" uid ".md")]
    (if flat?
      (fs/path out-dir filename)
      (let [[year month] (timestamp->year-month instant)]
        (fs/path out-dir year month filename)))))

(defn conversation-timestamp
  "Parse a conversation's :created-at as a java.time.Instant, or return nil if
  it is missing or not parseable.

  Presence alone used to be the whole check, back when the filename timestamp
  was derived with subs rather than Instant/parse. A present-but-malformed
  value now needs to be told apart from a missing one before it can reach
  conversation-output-path and abort the entire run with a raw
  DateTimeParseException, taking every well-formed conversation down with it.

  Returning the parsed Instant itself, rather than a bare boolean, lets a
  caller use one function both as the presence guard and as the source of the
  value passed on to conversation-output-path — so a conversation's timestamp
  is parsed exactly once per run instead of re-derived at each site that
  needs it.

  Conversations lacking a parseable timestamp cannot be filed into the
  YYYY/MM/ subtree and are skipped with a warning rather than crashing."
  [conversation]
  (let [created-at (:created-at conversation)]
    (when (some? created-at)
      (try
        (Instant/parse created-at)
        (catch DateTimeParseException _ nil)))))

(defn conversation-has-content?
  "Return true if at least one message in the conversation has non-empty content blocks.

  Conversations with all-empty content arrays are artefacts of aborted or
  zero-input sessions in the export and are skipped rather than emitted as
  content-free files."
  [conversation]
  (some #(seq (:content-blocks %)) (:messages conversation)))

(defn resolve-write-action
  "Decide what to do about writing to output-path, given whether it already
  exists and the configured collision-policy (:error, :overwrite, or :skip).

  Returns :write (path is free, or policy says to overwrite), :skip (path
  exists and policy says leave it alone), or :error (path exists and the
  default policy applies — refuse rather than silently clobber or skip)."
  [path-exists? collision-policy]
  (cond
    (not path-exists?)               :write
    (= collision-policy :overwrite)  :write
    (= collision-policy :skip)       :skip
    :else                            :error))

(defn plan-conversation-write
  "Decide what would happen to one conversation, without touching the
  filesystem beyond asking whether its output path already exists.

  instant is the conversation's :created-at already parsed to a
  java.time.Instant by conversation-timestamp — passed in rather than
  reparsed here so a run parses each conversation's timestamp exactly once.

  output-opts is the map of output-shaping options — where and whether to write:
    :flat?             nest under YYYY/MM/ or not
    :formatter         a UTC-zoned DateTimeFormatter overriding the default
                       filename timestamp, or nil — built once by
                       validate-date-format
    :collision-policy  :error (default), :overwrite, or :skip — what to do
                       when the computed output path already exists

  Returns a plan map: {:conversation c :path p :exists? bool :action a} where
  action is :write, :skip, or :error (see resolve-write-action).

  Deciding is split from writing so the whole run can be surveyed before any
  file is touched. Under the default :error policy a collision must abort the
  run, and that verdict is only trustworthy once every conversation has been
  checked — a per-conversation exit would write the conversations it happened
  to reach first and abort on the rest."
  [out-dir conversation instant output-opts]
  (let [{:keys [flat? formatter collision-policy]} output-opts
        output-path  (conversation-output-path out-dir conversation instant flat? formatter)
        path-exists? (fs/exists? output-path)]
    {:conversation conversation
     :path         output-path
     :exists?      path-exists?
     :action       (resolve-write-action path-exists? collision-policy)}))

(defn report-planned-write
  "Print what a dry run would do for one plan, in the conditional voice
  ('would write') that distinguishes a preview from a real run's report.

  An :error plan reports as a collision that would refuse the run — a dry run
  previews every conversation, including the ones that are the problem."
  [{:keys [path exists? action]}]
  (println (case action
             :error "would FAIL (exists)"
             :skip  "would skip (exists)"
             :write (if exists? "would overwrite" "would write"))
           (str path)))

(defn execute-planned-write
  "Carry out one plan against the filesystem and report what was done.

  render-opts is the map of rendering options — how the content is rendered —
  passed straight through to render/render-conversation (see it for keys).

  Only :write and :skip plans reach here: an :error plan aborts the run before
  any write begins (see report-collisions-and-exit). The :error branch below
  enforces that as a checked invariant rather than leaving it stated only in
  this comment — a caller that forgets to filter collisions out first gets a
  named exception instead of an unhandled fall-through."
  [{:keys [conversation path exists? action]} render-opts]
  (case action
    :skip
    (println "skipped (exists)" (str path))

    :write
    (let [content (render/render-conversation conversation render-opts)]
      (fs/create-dirs (fs/parent path))
      (spit (str path) content)
      (println (if exists? "overwrote" "wrote") (str path)))

    :error
    (throw (ex-info (str "execute-planned-write received an :error plan for " (str path)
                         "; callers must filter these out first (see report-collisions-and-exit).")
                     {:path path}))))

(defn report-collisions-and-exit
  "Report every colliding path found in the pass, then exit non-zero.

  Called only when at least one plan resolved to :error — i.e. the default
  collision policy met an existing file. Reports all collisions at once rather
  than the first one alone, so a single run tells the user everything they
  need to resolve, and exits without writing anything: an unresolved collision
  under the default policy refuses the whole run rather than leaving the output
  tree half-updated."
  [colliding-plans]
  (println "ERROR: output paths already exist:")
  (doseq [{:keys [path]} colliding-plans]
    (println "  " (str path)))
  (println)
  (println "Nothing was written. Use --overwrite to replace them or"
           "--skip-existing to leave them alone.")
  (System/exit 1))

;; ---------------------------------------------------------------------------
;; Main entry point
;; ---------------------------------------------------------------------------

(def usage-text
  "Full help text shown for -h, --help, or no arguments.

  Deliberately verbose about the output layout: by default the tool does not
  drop files at the root of the directory it is pointed at — it builds a
  YYYY/MM/ tree and derives each filename from the conversation. A user who
  expects flat output will point at the wrong place, so the contract is
  spelled out here rather than left for them to discover by surprise. --flat
  is the escape hatch for a user who wants to impose their own directory
  structure downstream instead."
  (str/join
   "\n"
   ["transcript-to-md — convert Claude conversation exports to Pandoc Markdown"
    ""
    "USAGE"
    "    transcript-to-md [--flat] [--date-format PATTERN] [--dry-run]"
    "                     [--overwrite | --skip-existing]"
    "                     [--tool-verbosity full|truncated|off]"
    "                     [--truncate-lines N] <input> [<out-dir>]"
    "    transcript-to-md -h | --help"
    ""
    "    Flags may lead or trail, but do not split them across a positional"
    "    argument: `--flat --date-format P <input> <out-dir>` and `<input>"
    "    <out-dir> --flat --date-format P` both parse. Splitting them is"
    "    rejected with an error naming the flag, not silently ignored."
    ""
    "INPUT"
    "    <input> is detected by file extension:"
    "      .zip    Claude.ai export ZIP        → Chat adapter (all conversations)"
    "      .json   conversations.json          → Chat adapter (all conversations)"
    "      .jsonl  Claude Code session file    → Code adapter (one conversation)"
    ""
    "    Code session files are at:"
    "      ~/.claude/projects/<project-slug>/<session-uuid>.jsonl"
    ""
    "OUTPUT"
    "    <out-dir> defaults to ./output if omitted."
    ""
    "    By default the output is opinionated. Files are NOT written flat into"
    "    <out-dir>. Each conversation becomes one Markdown file under a dated"
    "    subtree:"
    ""
    "      <out-dir>/YYYY/MM/<timestamp>_<slug>_<short-uuid>.md"
    ""
    "    YYYY, MM, and the timestamp come from each conversation's creation"
    "    time; the slug comes from its title; the short-uuid disambiguates."
    ""
    "    Point <out-dir> at your TOP-LEVEL transcripts folder — the one that"
    "    should contain the year folders — not at a per-file or per-month"
    "    location. The tool creates the YYYY/MM/ structure underneath it and"
    "    merges new conversations into the existing tree:"
    ""
    "      ~/Documents/transcripts/        <- point here"
    "      └── 2026/"
    "          └── 06/"
    "              └── 2026-06-20-161039Z_rediscovering-currying-in-ocaml_20bbd553.md"
    ""
    "    --flat disables the YYYY/MM/ nesting. Every file is written directly"
    "    under <out-dir> instead:"
    ""
    "      <out-dir>/<timestamp>_<slug>_<short-uuid>.md"
    ""
    "    Use --flat when you want to impose your own organization on the"
    "    output rather than adopt the tool's dated subtree."
    ""
    "    Conversations with no message content are skipped, not written empty."
    ""
    "TIMESTAMP FORMAT"
    "    The <timestamp> defaults to UTC in the form 2026-06-18-174634Z:"
    "    yyyy-MM-dd-HHmmss with a trailing Z marking it as UTC. UTC is used"
    "    deliberately — it makes the filename a pure function of the"
    "    conversation, identical no matter where or when the conversion runs."
    "    Seconds are included so two sessions started in the same minute sort"
    "    unambiguously and cannot collide."
    ""
    "    --date-format PATTERN overrides just the timestamp segment (not the"
    "    YYYY/MM/ nesting, which always tracks the same UTC instant). PATTERN"
    "    is a java.time.format.DateTimeFormatter pattern, formatted in UTC. For"
    "    example --date-format yyyy-MM-dd_HH-mm yields 2026-06-18_17-46. A"
    "    custom pattern is used verbatim with no appended Z; include a zone"
    "    indicator yourself if you want one. An invalid pattern is rejected"
    "    before any file is written."
    ""
    "COLLISIONS AND DRY RUN"
    "    If any conversation's computed output path already exists, the default"
    "    behavior is to refuse the whole run: print an error naming every"
    "    colliding path and exit without writing anything. This is deliberate —"
    "    the tool never silently overwrites or silently skips a file that"
    "    already exists, and it does not write a partial run: either every"
    "    conversation is written or none is."
    ""
    "    Every collision is reported at once, so one run tells you everything"
    "    you need to resolve rather than surfacing conflicts one at a time."
    ""
    "    --overwrite replaces existing files at colliding paths."
    "    --skip-existing leaves existing files alone and writes only the"
    "    conversations that are new. These two flags are mutually exclusive,"
    "    and either one lets an incremental re-export merge into a populated"
    "    tree without hitting the default refusal."
    ""
    "    --dry-run reports what would happen — write, overwrite, or skip — for"
    "    every conversation without touching the filesystem. Under the default"
    "    policy it also marks each colliding path as one that would fail the"
    "    run, previewing every conversation before exiting non-zero. Combine it"
    "    with --overwrite or --skip-existing to preview how a given collision"
    "    policy would resolve before committing to it."
    ""
    "TOOL VERBOSITY"
    "    Each assistant tool call is rendered inside a ::: Tool ::: fenced div."
    "    --tool-verbosity controls how much of each call is shown:"
    ""
    "      full        (default) the tool name and all of its inputs, with"
    "                  multi-line values (a Write's file content, a large"
    "                  Edit) rendered whole"
    "      truncated   the tool name and inputs, but multi-line values are"
    "                  capped at --truncate-lines lines with a marker noting"
    "                  how many were dropped. Single-line inputs are shown"
    "                  whole however long they are — the cap counts lines,"
    "                  and a single-line value is always within it. Use off"
    "                  for bounded output rather than a line cap."
    "      off         only the tool names — the audit trail of what ran, with"
    "                  no inputs and no result lines"
    ""
    "    The default is full, matching the tool's behavior before this switch"
    "    existed: these tiers only ever reduce what is shown."
    ""
    "    --truncate-lines N sets the cap used under truncated (default 20)."
    ""
    "EXAMPLES"
    "    # Convert one Code session into ./output/"
    "    transcript-to-md ~/.claude/projects/my-proj/abc123.jsonl"
    ""
    "    # Convert a Chat export ZIP into an existing transcripts tree"
    "    transcript-to-md ~/Downloads/export.zip ~/Documents/transcripts/"
    ""
    "    # Convert a Code session with no YYYY/MM nesting"
    "    transcript-to-md --flat ~/.claude/projects/my-proj/abc123.jsonl ~/Desktop/"
    ""
    "    # Use a custom filename timestamp format"
    "    transcript-to-md --date-format yyyy-MM-dd_HH-mm ~/Downloads/export.zip"
    ""
    "    # Preview what a re-run would do without writing anything"
    "    transcript-to-md --dry-run ~/Downloads/export.zip ~/Documents/transcripts/"
    ""
    "    # Re-run and replace any files that already exist"
    "    transcript-to-md --overwrite ~/Downloads/export.zip ~/Documents/transcripts/"
    ""
    "    # Trim tool calls to their names only"
    "    transcript-to-md --tool-verbosity off ~/Downloads/export.zip"
    ""
    "    # Keep tool inputs but cap long file contents at 10 lines"
    "    transcript-to-md --tool-verbosity truncated --truncate-lines 10 export.zip"]))

(defn print-usage
  "Print the full help text to stdout."
  []
  (println usage-text))

(defn report-cli-error
  "babashka.cli :error-fn — reports an argument error the library itself
  catches in the same clear-message, exit-1 voice as this tool's own
  validation, rather than letting an ExceptionInfo escape as a raw stack trace.
  Covers an unparseable value (--truncate-lines abc); a flag given with no value
  at all, which babashka.cli reports as coercing an implicit true (a bare
  --tool-verbosity at the end of argv); and, since cli-spec sets :restrict, a
  flag the spec does not declare (--dry-runn)."
  [{:keys [option msg]}]
  (println (str "Invalid --" (name option) ": " msg "."))
  (System/exit 1))

(def cli-spec
  "babashka.cli spec for the flags this tool recognizes.

  -h/--help, --flat, --date-format, --dry-run, --overwrite, --skip-existing,
  --tool-verbosity, and --truncate-lines so far. Positional arguments
  (<input>, <out-dir>) are not declared here — with :restrict set, babashka.cli
  returns every non-flag token in :args, in order, which is exactly the
  positional contract this tool has always had. Future switches get their
  entries added to this map, one per commit.

  :restrict makes an undeclared flag an error rather than a silently accepted
  option that swallows the following token as its value — without it, a typo
  such as --dry-runn consumes the next argument and the tool proceeds on a
  positional list quietly short by one.

  Every flag is coerced, including :date-format, whose :string coercion is what
  makes a valueless --date-format an error: an uncoerced flag with no value
  yields boolean true, which would reach validate-date-format as a non-string.

  :error-fn routes failures babashka.cli catches internally (an unrecognized
  flag, an unparseable --truncate-lines, a valueless flag) through
  report-cli-error instead of letting them surface as a raw ExceptionInfo — the
  tool is careful wherever it owns the check, so it should be careful here too."
  {:alias {:h :help}
   :restrict true
   :error-fn report-cli-error
   :coerce {:help            :boolean
            :flat            :boolean
            :date-format     :string
            :dry-run         :boolean
            :overwrite       :boolean
            :skip-existing   :boolean
            :tool-verbosity  :keyword
            :truncate-lines  :long}})

(def valid-tool-verbosities
  "The accepted --tool-verbosity values, in increasing terseness."
  #{:full :truncated :off})

(def illegal-filename-chars-pattern
  "Characters illegal in a Windows filename segment (< > : \" / \\ | ? *),
  plus control characters, matched against a --date-format pattern's
  *formatted* sample rather than the pattern string itself — a pattern's
  literal-quoted text can smuggle any of these characters into the rendered
  segment even though the pattern syntax itself is legal java.time. The check
  runs unconditionally on every platform; Windows, the project's stated
  primary platform, is what motivates the character set, since that is where
  an unfiltered separator turns into an InvalidPathException rather than an
  unremarkable extra path segment."
  #"[<>:\"/\\|?*\x00-\x1f]")

(defn validate-date-format
  "Confirm a --date-format pattern is a legal java.time pattern that renders to
  non-empty text with no character illegal in a filename, exiting with a clear
  message if not. Returns a UTC-zoned DateTimeFormatter built from the pattern
  when valid (or nil when no --date-format was supplied), rather than the bare
  pattern string, so the formatter this function already builds to probe the
  pattern is the same formatter callers use downstream — no site rebuilds a
  DateTimeFormatter from an unchanging pattern string on every conversation.
  Run once up front so a bad pattern fails before any conversation is
  processed, and reports a clear error rather than letting an
  IllegalArgumentException surface as a raw stack trace, an empty pattern
  silently produce a filename with a stranded leading underscore where the
  timestamp segment should be, or a separator-bearing pattern (e.g.
  yyyy/MM/dd) crash with a raw InvalidPathException on write — or, under
  --flat, silently smuggle a YYYY/MM-shaped subtree back in as though --flat
  had never been given.

  Both checks are run against the *formatted* sample, not the pattern string
  itself — an empty string is the obvious empty case, but a pattern made only
  of literal quoted text that happens to be blank would pass a blank-string
  check while still formatting to nothing, and the illegal-character check
  needs to see what the pattern actually renders to, not what it says."
  [date-format]
  (when date-format
    (try
      (let [formatter (utc-formatter date-format)
            formatted (.format formatter (Instant/now))]
        (cond
          (str/blank? formatted)
          (do (println "Invalid --date-format pattern: formats to an empty string.")
              (System/exit 1))

          (re-find illegal-filename-chars-pattern formatted)
          (do (println (str "Invalid --date-format pattern: formats to \"" formatted
                            "\", which contains a character not allowed in a filename"
                            " (one of < > : \" / \\ | ? *, or a control character)."))
              (println "Choose a pattern that avoids path separators and reserved filename characters.")
              (System/exit 1))

          :else
          formatter))
      (catch IllegalArgumentException e
        (println (str "Invalid --date-format pattern: " (.getMessage e)))
        (System/exit 1)))))

(defn resolve-collision-policy
  "Turn the --overwrite / --skip-existing flags into a :collision-policy
  keyword (:overwrite, :skip, or :error, the default). Exits with a clear
  message if both flags are given — they name mutually exclusive policies,
  so there is no sensible way to honor both."
  [{:keys [overwrite skip-existing]}]
  (cond
    (and overwrite skip-existing)
    (do (println "ERROR: --overwrite and --skip-existing are mutually exclusive.")
        (System/exit 1))

    overwrite     :overwrite
    skip-existing :skip
    :else         :error))

(defn resolve-render-opts
  "Build the render-opts map from the --tool-verbosity and --truncate-lines
  flags. Defaults to :full verbosity (the pre-switch behavior). Exits with a
  clear message on an unrecognized --tool-verbosity value rather than silently
  falling through to full. --truncate-lines defaults to
  render/default-truncate-lines and is only consulted under :truncated; a
  zero or negative value is rejected rather than allowed to flow into
  truncate-value-lines, where it would drop every line while the marker
  over-reports how many were dropped."
  [{:keys [tool-verbosity truncate-lines]}]
  (let [verbosity (or tool-verbosity :full)]
    (when-not (valid-tool-verbosities verbosity)
      (println (str "Invalid --tool-verbosity: " (name verbosity)
                    ". Expected one of: full, truncated, off."))
      (System/exit 1))
    (when (and truncate-lines (<= truncate-lines 0))
      (println (str "Invalid --truncate-lines: " truncate-lines
                    ". Expected a positive integer."))
      (System/exit 1))
    {:tool-verbosity verbosity
     :truncate-lines (or truncate-lines render/default-truncate-lines)}))

(defn flag-shaped?
  "True when a token looks like a flag rather than a positional argument —
  i.e. it starts with a dash. The only signal available at the <out-dir>
  position for telling a directory name from a flag babashka.cli left
  unparsed."
  [token]
  (str/starts-with? token "-"))

(defn reject-unparsed-args
  "Exit with a clear message when what babashka.cli left in :args after
  <input> is not a legal <out-dir> and nothing else. Two rules, because the
  two positions carry different information:

  - At the <out-dir> position (the first leftover), reject a flag-shaped
    token and accept a bare one. Shape is the only signal here: a lone
    leftover is structurally in the right place for <out-dir>, so a count
    rule cannot tell `--flat <input> --dry-run` from `--flat <input> out`.
  - Past <out-dir> (the second leftover and beyond), reject on count alone.
    The tool takes at most two positionals, so anything there is a user error
    whatever its shape.

  babashka.cli/parse-args scans flags until the first non-flag token, which
  switches it into positional mode permanently: every later token lands in
  :args verbatim, flags included. So a flag placed after a positional is only
  left unparsed when another flag came first — `--flat <input> --date-format
  yyyy <out-dir>` strands --date-format in :args, while the same shape with no
  leading flag parses fine, because flag-scanning had not yet been switched
  off. Unparsed tokens are inspected here rather than destructured away: bind
  <out-dir> before checking and an unparsed flag is silently accepted *as* the
  out-dir, writing output into a directory named `--dry-run`.

  A `--` separator is consumed by babashka.cli rather than passed through, so
  a deliberately escaped literal is indistinguishable here from an unparsed
  flag; escaping a flag only to have it dropped is the same silent failure, so
  both are rejected. The cost is that an out-dir genuinely named `--flat` is
  unreachable. Only the wording follows the shape, to name the fix. A flag
  anywhere in the run is reported flag-first, since it is the cause even when
  its value or the real out-dir precedes it in the leftovers."
  [after-input]
  (let [[out-dir & beyond-out-dir] after-input]
    (when (or (seq beyond-out-dir)
              (and out-dir (flag-shaped? out-dir)))
      (let [flags (filter flag-shaped? after-input)]
        (println (str "Unexpected argument(s) after <input>: "
                      (str/join " " (concat flags (remove flag-shaped? beyond-out-dir)))))
        (if (seq flags)
          (println (str "A flag placed after a positional argument is not parsed"
                        " when another flag precedes it.\n"
                        "Group flags before or after the positional arguments,"
                        " not between them."))
          (println "This tool takes at most two positional arguments.")))
      (System/exit 1))))

(defn -main [& args]
  (let [{:keys [args opts]} (cli/parse-args args cli-spec)
        [path & after-input] args]
    (when (or (:help opts) (nil? path))
      (print-usage)
      (System/exit (if (:help opts) 0 1)))
    (reject-unparsed-args after-input)
    (let [out-dir      (or (first after-input) "output")
          dry-run?     (boolean (:dry-run opts))
          output-opts  {:flat?            (boolean (:flat opts))
                        :formatter        (validate-date-format (:date-format opts))
                        :collision-policy (resolve-collision-policy opts)}
          render-opts  (resolve-render-opts opts)
          conversations (cond
                          (or (str/ends-with? path ".zip")
                              (str/ends-with? path ".json"))
                          (process-chat-source path)

                          (str/ends-with? path ".jsonl")
                          (process-code-source path)

                          :else
                          (do (println "Unknown file type:" path)
                              (System/exit 1)))]
      (let [content-conversations (filter conversation-has-content? conversations) ; drop aborted/zero-input sessions
            conv+instant          (map (fn [conv] [conv (conversation-timestamp conv)])
                                        content-conversations)] ; parse each :created-at exactly once
        (doseq [[conv instant] conv+instant
                :when (nil? instant)]
          (println "skipped" (:id conv)
                   (if (:created-at conv)
                     "(:created-at is not a parseable timestamp — cannot derive an output filename)"
                     "(no :created-at timestamp — cannot derive an output filename)")))
        (let [plans (->> conv+instant
                         (filter second)
                         (map (fn [[conv instant]]
                                (plan-conversation-write out-dir conv instant output-opts))))
              colliding-plans (filter #(= :error (:action %)) plans)]
          ;; Survey the whole run before touching anything: under the default
          ;; policy a single collision refuses the entire run, and a dry run must
          ;; preview every conversation rather than stopping at the first problem.
          (cond
            dry-run?
            (do (run! report-planned-write plans)
                (when (seq colliding-plans)
                  (println)
                  (println (count colliding-plans)
                           "output path(s) already exist. Use --overwrite to replace them"
                           "or --skip-existing to leave them alone.")
                  (System/exit 1)))

            (seq colliding-plans)
            (report-collisions-and-exit colliding-plans)

            :else
            (run! #(execute-planned-write % render-opts) plans)))))))

(when (= *file* (System/getProperty "babashka.file"))
  (apply -main *command-line-args*))
