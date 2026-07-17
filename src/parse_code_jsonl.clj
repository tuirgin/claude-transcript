#!/usr/bin/env bb

(ns parse-code-jsonl
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.string :as str]))

;; Content blocks are the unit of message payload. A block is one of:
;;   {:type :text,       :text "..."}
;;   {:type :tool-use,   :id "...", :name "...", :input {...}}
;;   {:type :tool-result :tool-use-id "...", :content [...]}
;; Anything else is dropped.

(defn normalize-content-block [raw-block]
  (let [block-type (get raw-block "type")]
    (case block-type
      "text"        {:type :text
                     :text (get raw-block "text" "")}
      "tool_use"    {:type :tool-use
                     :id   (get raw-block "id")
                     :name (get raw-block "name")
                     :input (get raw-block "input" {})}
      "tool_result" {:type        :tool-result
                     :tool-use-id (get raw-block "tool_use_id")
                     :content     (get raw-block "content")}
      nil)))

(defn normalize-content [raw-content]
  (cond
    (string? raw-content)
    [{:type :text :text raw-content}]

    (sequential? raw-content)
    (->> raw-content
         (map normalize-content-block)
         (filter some?))

    :else []))

(defn normalize-record [raw-record]
  (let [message (get raw-record "message" {})]
    {:id             (get raw-record "uuid")
     :parent-id      (get raw-record "parentUuid")
     :timestamp      (get raw-record "timestamp")
     :role           (if (= (get raw-record "type") "user") :human :assistant)
     :content-blocks (normalize-content (get message "content"))}))

(defn conversation-record? [raw-record]
  (contains? #{"user" "assistant"} (get raw-record "type")))

(defn read-parsed-lines
  "Read all lines from file-path, trim whitespace, and parse each as JSON.

  Returns a vector of successfully-parsed JSON objects. Malformed lines are
  dropped silently. This is the single read-and-parse pass that the
  per-concern extractors (parse-jsonl-file, session-title) are built on, and
  that parse-session-file calls once to derive both records and title without
  re-reading the file. Calling the individual extractors in sequence reads the
  file once each; use parse-session-file when both values are needed."
  [file-path]
  (->> (fs/read-all-lines file-path)
       (map str/trim)
       (filter seq)
       (keep (fn [line]
               (try (json/parse-string line)
                    (catch Exception _ nil))))
       vec))

(defn parse-jsonl-file
  "Return the normalized conversation records from a Code session JSONL file."
  [file-path]
  (->> (read-parsed-lines file-path)
       (filter conversation-record?)
       (map normalize-record)))

(defn session-title
  "Return the session's title from the latest ai-title record, or nil.

  Claude Code records an ai-title line whenever the harness (re)generates a
  human-readable title for the session; the title evolves as the conversation
  grows, so the last non-empty aiTitle is the authoritative one. This mirrors
  the oracle script's session_title policy."
  [file-path]
  (->> (read-parsed-lines file-path)
       (filter #(= "ai-title" (get % "type")))
       (keep #(get % "aiTitle"))
       (remove str/blank?)
       last))

(defn session-provenance
  "Return a map of provenance fields from the first non-isMeta user record.

  Reads entrypoint, cwd, version, and gitBranch from the top-level raw record.
  Any absent field is omitted from the returned map rather than emitted as nil.
  Returns an empty map when no qualifying record exists."
  [parsed-lines]
  (let [source-record (->> parsed-lines
                           (filter #(and (= "user" (get % "type"))
                                         (not (get % "isMeta"))))
                           first)]
    (if source-record
      (into {} (keep (fn [[field key]]
                       (when-let [v (get source-record field)]
                         [key v]))
                     [["entrypoint"  :entrypoint]
                      ["cwd"         :cwd]
                      ["version"     :claude-code-version]
                      ["gitBranch"   :git-branch]]))
      {})))

(defn parse-session-file
  "Parse a Code session JSONL file in a single read and return the normalized
  conversation records, the session title, and session provenance.

  Returns {:records [...] :title string-or-nil :provenance {...}}. Use this in
  preference to calling parse-jsonl-file and session-title separately, which
  would read and parse the file twice."
  [file-path]
  (let [parsed (read-parsed-lines file-path)
        records (->> parsed
                     (filter conversation-record?)
                     (map normalize-record))
        title   (->> parsed
                     (filter #(= "ai-title" (get % "type")))
                     (keep #(get % "aiTitle"))
                     (remove str/blank?)
                     last)
        provenance (session-provenance parsed)]
    {:records records :title title :provenance provenance}))

(defn -main [& args]
  (let [path (first args)]
    (when-not path
      (println "Usage: parse_code_jsonl.clj <session.jsonl>")
      (System/exit 1))
    (let [records (parse-jsonl-file path)]
      (doseq [record (take 3 records)]
        (prn record)))))

;; Run -main only on direct invocation, not when required by another namespace
;; (e.g. the threading driver loads parse-jsonl-file without triggering output).
(when (= *file* (System/getProperty "babashka.file"))
  (apply -main *command-line-args*))
