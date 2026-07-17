#!/usr/bin/env bb

(ns render
  "Render a normalized, threaded conversation to Pandoc Markdown.

  Accepts the output shape produced by the adapters (parse-code-jsonl,
  parse-chat-json) after threading: a conversation map with :id, :title,
  :created-at, :updated-at, :summary (optional), and :messages (a sequence
  of normalized records with :id, :timestamp, :role, :content-blocks).

  Output format:
    - YAML front matter (title, date, created-at, updated-at, uuid, source;
      Code sessions additionally carry entrypoint, cwd, claude-code-version,
      git-branch when present)
    - Two blank lines after the closing ---
    - ## Summary section with summary text as a blockquote (omitted if absent)
    - ## Messages section
    - Human turns:    ### Human — <ISO timestamp>
    - Assistant turns: #### Assistant — <ISO timestamp>
    - Tool blocks: contiguous runs of :tool-use / :tool-result blocks are
      grouped into a single ::: Tool / ::: fenced div with blockquoted
      internals so VS Code can fold them. A text block interrupts a tool
      group and starts a new one."
  (:require [clojure.string :as str]))

;; ---------------------------------------------------------------------------
;; YAML front matter
;; ---------------------------------------------------------------------------

(defn date-portion
  "Extract the YYYY-MM-DD date prefix from an ISO 8601 timestamp string."
  [iso-timestamp]
  (when iso-timestamp
    (subs iso-timestamp 0 10)))

(defn quote-yaml-scalar
  "Wrap a YAML scalar value in double quotes, escaping embedded backslashes
  and double-quote characters so the result is always valid YAML regardless
  of the value's content (colons, special characters, etc.)."
  [value]
  (str "\""
       (-> (str value)
           (str/replace "\\" "\\\\")
           (str/replace "\"" "\\\""))
       "\""))

(defn render-optional-front-matter-field
  "Render one optional YAML front matter line, or empty string when value is absent."
  [key-name value]
  (if value
    (str key-name ": " (quote-yaml-scalar value) "\n")
    ""))

(defn render-front-matter
  "Render YAML front matter block for a conversation.

  Always emits: title, date, created-at, updated-at, uuid, source.
  For Code sessions (source: claude-code), additionally emits whichever of
  entrypoint, cwd, claude-code-version, and git-branch are present on the
  conversation map. Absent optional fields are omitted rather than emitted empty."
  [conversation]
  (str "---\n"
       "title: " (quote-yaml-scalar (:title conversation)) "\n"
       "date: " (date-portion (:created-at conversation)) "\n"
       "created-at: " (:created-at conversation) "\n"
       "updated-at: " (:updated-at conversation) "\n"
       "uuid: " (:id conversation) "\n"
       "source: " (:source conversation) "\n"
       (render-optional-front-matter-field "entrypoint"          (:entrypoint conversation))
       (render-optional-front-matter-field "cwd"                 (:cwd conversation))
       (render-optional-front-matter-field "claude-code-version" (:claude-code-version conversation))
       (render-optional-front-matter-field "git-branch"          (:git-branch conversation))
       "---"))

;; ---------------------------------------------------------------------------
;; Tool block rendering
;; ---------------------------------------------------------------------------

(defn truncate-value-lines
  "Cap a sequence of value lines at truncate-limit, appending a marker line
  reporting how many lines were dropped.

  Returns the lines unchanged when truncate-limit is nil (no truncation) or the
  line count is within the limit. marker-fn receives the dropped count and
  returns the marker line's own text, unindented — indentation is not this
  function's concern. The caller (render-input-pair) applies its own
  blockquote/code-block indentation uniformly to every line this function
  returns, kept lines and marker alike, so the marker stays visually part of
  the same indented block rather than carrying indentation of its own."
  [value-lines truncate-limit marker-fn]
  (if (and truncate-limit (> (count value-lines) truncate-limit))
    (let [kept    (take truncate-limit value-lines)
          dropped (- (count value-lines) truncate-limit)]
      (concat kept [(marker-fn dropped)]))
    value-lines))

(defn render-input-pair
  "Render one tool-input key/value as blockquoted lines.

  A single-line value renders inline: '> - key: value'. A multi-line value
  (e.g. a Write tool's file content, which carries its own newlines and may
  contain markdown headings, '---' fences, or list markers) renders with the
  key on its own line, a blank blockquoted line, then each value line indented
  six spaces past the blockquote marker: two to align under the list item plus
  four more to trigger Markdown's indented-code-block rule. That rule makes the
  whole value preformatted text — headings, rules, and list syntax inside it
  are inert, so nothing in it can be parsed as document structure or leak into
  VS Code's outline.

  truncate-limit caps a multi-line value at that many lines, appending a
  '... (N more lines truncated)' marker in the same indented-code style. A nil
  limit (the default and the 'full' verbosity tier) renders the value whole.

  Single-line values are never truncated, whatever their length: the cap counts
  lines, and a single-line value is always within it. Cutting mid-string would
  turn a long path or command into something that reads as a shorter valid one,
  which is worse than showing it whole. :off is the tier for bounded output."
  [pair-key pair-value truncate-limit]
  (let [value-str (str pair-value)]
    (if (str/includes? value-str "\n")
      (let [value-lines   (str/split-lines value-str)
            kept-lines    (truncate-value-lines
                           value-lines
                           truncate-limit
                           (fn [dropped]
                             (str "... (" dropped " more line"
                                  (when (> dropped 1) "s") " truncated)")))
            indented-value-lines (map #(str ">       " %) kept-lines)]
        (str/join "\n"
                  (concat [(str "> - " (name pair-key) ":") ">"]
                          indented-value-lines)))
      (str "> - " (name pair-key) ": " value-str))))

(def default-truncate-lines
  "Line cap applied to multi-line tool-input values under :tool-verbosity
  :truncated when render-opts carries no :truncate-lines. Defined here rather
  than only at the CLI layer so the two render-opts keys are independent: a
  library caller that passes {:tool-verbosity :truncated} alone still gets
  truncation, instead of the tier silently behaving like :full because
  :truncate-lines was nil."
  20)

(defn render-tool-use-entry
  "Render one tool call as blockquoted lines inside a fenced div.

  Input fields are rendered as a bullet list. Any input map key with a nil
  or blank value is omitted.

  render-opts governs verbosity:
    :tool-verbosity :off        emit only the '> **Tool: <name>**' line, no
                                inputs — the audit trail of what ran without
                                the content
    :tool-verbosity :truncated  render inputs, capping multi-line values at
                                :truncate-lines lines (default-truncate-lines
                                when :truncate-lines is not given)
    :tool-verbosity :full (or nil) render inputs whole (the default)"
  [tool-use-block render-opts]
  (let [{:keys [tool-verbosity truncate-lines]} render-opts
        tool-name (:name tool-use-block)
        tool-line (str "> **Tool: " tool-name "**")]
    (if (= tool-verbosity :off)
      tool-line
      (let [truncate-limit (when (= tool-verbosity :truncated)
                              (or truncate-lines default-truncate-lines))
            input-pairs (->> (:input tool-use-block)
                             (filter (fn [[_ v]] (and (some? v) (not= v ""))))
                             (map (fn [[k v]] (render-input-pair k v truncate-limit))))]
        (str/join "\n"
                  (concat [tool-line]
                          (when (seq input-pairs) [">"])
                          input-pairs))))))

(defn render-tool-result-line
  "Render the 'Tool Result' summary line for a named tool call.

  Result content is intentionally omitted — the tool name and invocation are
  sufficient for a folded summary. The structured result data is carried on the
  normalized blocks and available for a future --include-tool-results rendering
  option; the drop here is a deliberate prose-only policy choice."
  [tool-name]
  (str "> **Tool Result: " tool-name "**"))

(defn render-tool-group
  "Render a contiguous run of tool-use/tool-result blocks as a single fenced div.

  Iterates the :tool-use blocks in the group; each use is rendered with its
  inputs followed by a Tool Result summary line using the tool's own name.
  Result blocks are carried in the normalized record but not rendered here
  (see render-tool-result-line for the policy rationale).

  Under :tool-verbosity :off the Tool Result line is suppressed too, leaving
  just the '> **Tool: <name>**' lines — the whole group collapses to the audit
  trail of which tools ran. render-opts is threaded through to
  render-tool-use-entry, which applies the verbosity tier.

  Adjacent uses are separated by a blockquoted blank line ('>') inserted at the
  join between per-use line groups, rather than appended inside each branch —
  two consecutive '>'-prefixed lines with nothing between them are one Markdown
  paragraph, so without this separator one use's last line runs on into the
  next use's first line. Expressing the separation once at the join means a
  future verbosity tier cannot omit it by forgetting to append it locally.

  Returns nil when the group contains no :tool-use blocks — this occurs in Code
  JSONL where tool results travel in the user message that follows the
  assistant's call, arriving without a paired tool-use in the same record."
  [tool-blocks render-opts]
  (let [uses  (filter #(= :tool-use (:type %)) tool-blocks)
        off?  (= (:tool-verbosity render-opts) :off)]
    (when (seq uses)
      (let [per-use-lines (map (fn [use-block]
                                  (let [tool-name   (:name use-block)
                                        use-lines   (str/split-lines (render-tool-use-entry use-block render-opts))
                                        result-line (render-tool-result-line tool-name)]
                                    (if off?
                                      use-lines
                                      (concat use-lines [">" result-line]))))
                                uses)
            inner-lines   (apply concat (interpose [">"] per-use-lines))]
        (str/join "\n"
                  (concat ["::: Tool"]
                          inner-lines
                          [":::"]))))))

;; ---------------------------------------------------------------------------
;; Content block sequence → rendered segments
;; ---------------------------------------------------------------------------

(def fence-delimiter-pattern
  "Matches the opening or closing line of a fenced code block.
  Captures the fence run (backticks or tildes) so the caller can record which
  character opened the fence and close only on the same character."
  #"^(\s*)(```+|~~~+)")

(defn map-lines-outside-fences
  "Apply line-transform to every line in text that is outside a fenced code block.

  Fence tracking rules (same as shift-body-headings):
    - A fence opens on a line whose first non-whitespace content is three or more
      backticks or three or more tildes (optionally followed by an info string).
    - A backtick fence closes only on a matching backtick line; likewise for tildes.
    - Lines inside a fence are passed through unchanged.

  line-transform receives a single line string and returns zero or more lines as
  a sequence. Lines inside fences are passed through as a single-element sequence
  without calling line-transform."
  [text line-transform]
  (->> (str/split-lines text)
       (reduce (fn [[acc fence-char] line]
                 (if-let [[_ _ fence-run] (re-find fence-delimiter-pattern line)]
                   (let [this-char (first fence-run)]
                     (if (nil? fence-char)
                       [(into acc [line]) this-char]
                       (if (= this-char fence-char)
                         [(into acc [line]) nil]
                         [(into acc [line]) fence-char])))
                   (if (nil? fence-char)
                     [(into acc (line-transform line)) nil]
                     [(into acc [line]) fence-char])))
               [[] nil])
       first
       (str/join "\n")))

(defn normalize-list-spacing
  "Ensure a blank line precedes every Markdown list item that follows non-blank prose.

  The Claude export stores message text verbatim, which frequently has the form:
    'Intro sentence:\n- item one\n- item two'
  Pandoc requires a blank line before a list for it to be recognized as such.
  This pass inserts that blank line wherever a '- ' list line immediately follows
  a non-blank, non-list line.

  Lines inside fenced code blocks are passed through unchanged."
  [text]
  (let [;; normalize-list-spacing is stateful across lines (it checks the previous
        ;; line), so we track that state in a separate atom threaded through the
        ;; transform. map-lines-outside-fences calls the transform one line at a
        ;; time, so we maintain last-outside-line across calls.
        last-outside-line (atom nil)]
    (map-lines-outside-fences
     text
     (fn [line]
       (let [prev                @last-outside-line
             list-line?          (str/starts-with? line "- ")
             prev-non-blank?     (and prev (not (str/blank? prev)))
             prev-non-list?      (and prev (not (str/starts-with? prev "- ")))
             needs-blank-before? (and list-line? prev-non-blank? prev-non-list?)]
         (reset! last-outside-line line)
         (if needs-blank-before?
           ["" line]
           [line]))))))

(defn strip-rules-before-headings
  "Remove horizontal rules that immediately precede a heading.

  Claude reflexively emits a horizontal rule ('---' on its own line) as a spatial
  separator before headings it writes inside a message. A rule sitting just before
  a heading — regardless of intervening blank lines — is pure noise: the heading
  already marks the section boundary. This pass drops the rule and the blank lines
  between it and the heading, keeping the heading.

  Rules that separate sub-portions WITHIN a section (a rule NOT followed by a
  heading) are left intact — those carry meaning.

  Lines inside fenced code blocks are passed through unchanged — a '---' line
  inside a YAML or Markdown fence must not be treated as a horizontal rule.

  Implementation note: the rule-before-heading pattern spans multiple lines and
  cannot be handled by a single-line transform. State is threaded via atoms: a
  candidate rule line is held in pending-rule rather than emitted immediately.
  If the next non-blank outside-fence line is a heading, the pending rule and
  any intervening blanks are discarded. Otherwise they are flushed before the
  current line.

  A sentinel non-heading line is appended before processing so that a rule at
  the very end of the text (with no following line to trigger the flush) is
  emitted correctly. The sentinel is stripped from the result afterward."
  [text]
  (let [sentinel      "sentinel-non-heading-7f3a"
        pending-rule   (atom nil)
        pending-blanks (atom [])
        processed      (map-lines-outside-fences
                        (str text "\n" sentinel)
                        (fn [line]
                          (let [rule?    (re-matches #"-{3,}[ \t]*" line)
                                heading? (re-find #"^#+ " line)
                                blank?   (str/blank? line)]
                            (cond
                              (and heading? @pending-rule)
                              (do (reset! pending-rule nil)
                                  (reset! pending-blanks [])
                                  [line])

                              heading?
                              [line]

                              rule?
                              (let [flushed (when @pending-rule
                                              (into [@pending-rule] @pending-blanks))]
                                (reset! pending-rule line)
                                (reset! pending-blanks [])
                                (or flushed []))

                              (and blank? @pending-rule)
                              (do (swap! pending-blanks conj line)
                                  [])

                              :else
                              (let [flushed (when @pending-rule
                                              (into [@pending-rule] @pending-blanks))]
                                (reset! pending-rule nil)
                                (reset! pending-blanks [])
                                (into (or flushed []) [line]))))))]
    ;; Drop the sentinel line appended above.
    (str/replace processed (re-pattern (str "\n" sentinel "$")) "")))

(defn tool-block? [block]
  (contains? #{:tool-use :tool-result} (:type block)))

;; ---------------------------------------------------------------------------
;; Message rendering
;; ---------------------------------------------------------------------------

(def role-heading-level
  "Single source of truth for the ATX heading level assigned to each role.
  Both the role heading string and the body-heading shift amount are derived
  from this map so they can never drift out of sync."
  {:human 3, :assistant 4})

(def role-display-name {:human "Human", :assistant "Assistant"})

(defn role-heading
  "Produce the markdown heading line for a message turn."
  [role timestamp]
  (let [level (get role-heading-level role)
        hashes (str/join (repeat level "#"))]
    (str hashes " " (get role-display-name role) " — " timestamp)))

(def body-heading-pattern
  "Matches an ATX heading line, capturing the hash run and the title text."
  #"^(#+) (.*)")

(defn shallowest-body-heading-level
  "Return the smallest ATX heading level present in text, ignoring fenced code.

  Returns nil when text contains no body headings outside fences. The shift in
  shift-body-headings is computed relative to this level so the whole body tree
  is anchored by its shallowest heading rather than each heading independently."
  [text]
  (let [levels (atom [])]
    (map-lines-outside-fences
     text
     (fn [line]
       (when-let [[_ hashes _] (re-find body-heading-pattern line)]
         (swap! levels conj (count hashes)))
       [line]))
    (when (seq @levels)
      (apply min @levels))))

(defn shift-body-headings
  "Re-anchor every ATX heading in text so the body nests one level below the turn.

  Markdown nesting requires the shallowest heading a message writes to sit at
  exactly speaker-level + 1 — never a jump (e.g. ## directly under a #### turn).
  The shift is therefore computed once from the shallowest body heading:

    shift = (speaker-level + 1) - shallowest-body-level

  and applied uniformly to every body heading. This anchors the shallowest at
  speaker-level + 1 while preserving the relative nesting among deeper headings:
  a ##/### pair under a #### turn becomes #####/######. The shift may be negative
  when the source already nests deeper than needed, promoting those headings up.

  Lines inside fenced code blocks are passed through unchanged via
  map-lines-outside-fences — '#' comment lines in shell or Python blocks
  must not be promoted or demoted."
  [text speaker-level]
  (if-let [shallowest (shallowest-body-heading-level text)]
    (let [shift (- (inc speaker-level) shallowest)]
      (map-lines-outside-fences
       text
       (fn [line]
         (if-let [[_ hashes title] (re-find body-heading-pattern line)]
           (let [new-level (max 1 (+ (count hashes) shift))
                 new-hashes (str/join (repeat new-level "#"))]
             [(str new-hashes " " title)])
           [line]))))
    text))

(defn render-content-blocks
  "Render a message's :content-blocks to a sequence of rendered string segments.

  Walks blocks left to right, accumulating contiguous tool blocks into a group
  that flushes as a single fenced div when interrupted by a text block or at
  the end. Text blocks are rendered directly.

  speaker-level is the ATX heading level of the enclosing role heading; it is
  threaded into shift-body-headings so body headings nest under the turn.
  render-opts is passed to render-tool-group to apply the verbosity tier."
  [content-blocks speaker-level render-opts]
  (let [[segments pending-tools]
        (reduce (fn [[segments tool-group] block]
                  (cond
                    (tool-block? block)
                    [segments (conj tool-group block)]

                    (= :text (:type block))
                    (let [flushed (when (seq tool-group)
                                    (render-tool-group tool-group render-opts))
                          text    (-> (:text block)
                                       strip-rules-before-headings
                                       normalize-list-spacing
                                       (shift-body-headings speaker-level))]
                      [(cond-> segments
                         (some? flushed) (conj flushed)
                         (seq text)      (conj text))
                       []])

                    :else
                    [segments tool-group]))
                [[] []]
                content-blocks)
        final-segments (if (seq pending-tools)
                         (if-let [rendered (render-tool-group pending-tools render-opts)]
                           (conj segments rendered)
                           segments)
                         segments)]
    final-segments))

(defn render-message
  "Render one normalized message record to a markdown string.

  render-opts is threaded through to the tool-block rendering to apply the
  verbosity tier."
  [message render-opts]
  (let [role     (:role message)
        level    (get role-heading-level role)
        heading  (role-heading role (:timestamp message))
        segments (render-content-blocks (:content-blocks message) level render-opts)]
    (str/join "\n\n"
              (cons heading segments))))

;; ---------------------------------------------------------------------------
;; Summary section
;; ---------------------------------------------------------------------------

(def conversation-overview-prefix "**Conversation Overview**")

(defn render-summary-section
  "Render the ## Summary section as a blockquote, or nil if no summary.

  Chat export summaries begin with the literal text '**Conversation Overview**'
  followed by a blank line. That prefix is promoted to a ### subheading matching
  the reference output format; the remainder of the summary is blockquoted."
  [summary-text]
  (when (and summary-text (not (str/blank? summary-text)))
    (let [[body subheading]
          (if (str/starts-with? summary-text conversation-overview-prefix)
            [(-> summary-text
                 (subs (count conversation-overview-prefix))
                 (str/replace #"^\n+" ""))
             "### Conversation Overview"]
            [summary-text nil])
          quoted-lines (->> (str/split-lines body)
                            (map #(if (str/blank? %) ">" (str "> " %))))]
      (str/join "\n\n"
                (cond-> ["## Summary"]
                  subheading (conj subheading)
                  true       (conj (str/join "\n" quoted-lines)))))))

;; ---------------------------------------------------------------------------
;; Full conversation rendering
;; ---------------------------------------------------------------------------

(defn render-conversation
  "Render a full normalized conversation map to a Pandoc Markdown string.

  render-opts controls tool-block verbosity:
    :tool-verbosity  :full (default), :truncated, or :off
    :truncate-lines  the line cap for multi-line tool-input values under
                     :truncated; defaults to default-truncate-lines when
                     omitted, so the two keys can be set independently — a
                     caller can pass :tool-verbosity :truncated alone and
                     still get truncation
  Omitting render-opts (the single-arity form) renders at full verbosity,
  identical to the tool's behavior before the --tool-verbosity switch existed."
  ([conversation]
   (render-conversation conversation nil))
  ([conversation render-opts]
   (let [front-matter     (render-front-matter conversation)
         summary-section  (render-summary-section (:summary conversation))
         messages-heading "## Messages"
         rendered-messages (map #(render-message % render-opts) (:messages conversation))
         body-sections    (cond-> []
                            summary-section       (conj summary-section)
                            true                  (conj messages-heading)
                            (seq rendered-messages) (into rendered-messages))]
     (str front-matter
          "\n\n\n"
          (str/join "\n\n" body-sections)
          "\n"))))

(defn -main [& _args]
  (println "render.clj: import and call render-conversation from another script."))

(when (= *file* (System/getProperty "babashka.file"))
  (apply -main *command-line-args*))
