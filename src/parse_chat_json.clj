#!/usr/bin/env bb

(ns parse-chat-json
  "Chat export adapter: normalize conversations.json to the common record shape.

  A Claude.ai Chat export ZIP contains conversations.json, a JSON array of
  conversation objects. Each conversation holds a list of chat_messages. This
  namespace reads that file and produces a sequence of conversation maps — one
  per top-level conversation — each containing the messages linearized via the
  shared thread-records core.

  The common record shape each message normalizes to:
    {:id             string   — message UUID
     :parent-id      string?  — parent message UUID, or nil for root messages
     :timestamp      string   — ISO 8601 from created_at
     :role           keyword  — :human or :assistant
     :content-blocks vector   — normalized content blocks (see below)}

  Content block shapes:
    {:type :text,        :text \"...\"}
    {:type :tool-use,    :id \"...\", :name \"...\", :input {...}}
    {:type :tool-result, :message \"...\", :display-content \"...\"}

  The root sentinel 00000000-0000-4000-8000-000000000000 is rewritten to nil
  during normalization so that thread-records (which expects :parent-id nil for
  root messages) requires no Chat-specific knowledge."
  (:require [babashka.fs :as fs]
            [cheshire.core :as json]
            [clojure.java.io :as io]))

(def chat-root-sentinel "00000000-0000-4000-8000-000000000000")

(defn normalize-parent-id
  "Rewrite the Chat root sentinel to nil; pass all other parent UUIDs through."
  [raw-parent-uuid]
  (when (not= raw-parent-uuid chat-root-sentinel)
    raw-parent-uuid))

(defn normalize-chat-content-block [raw-block]
  (let [block-type (get raw-block "type")]
    (case block-type
      "text"        {:type :text
                     :text (get raw-block "text" "")}
      "tool_use"    {:type  :tool-use
                     :id    (get raw-block "id")
                     :name  (get raw-block "name")
                     :input (get raw-block "input" {})}
      "tool_result" {:type            :tool-result
                     :message         (get raw-block "message")
                     :display-content (get raw-block "display_content")}
      nil)))

(defn normalize-chat-content [raw-content]
  (cond
    (string? raw-content)
    [{:type :text :text raw-content}]

    (sequential? raw-content)
    (->> raw-content
         (map normalize-chat-content-block)
         (filter some?))

    :else []))

(defn normalize-chat-message [raw-message]
  {:id             (get raw-message "uuid")
   :parent-id      (normalize-parent-id (get raw-message "parent_message_uuid"))
   :timestamp      (get raw-message "created_at")
   :role           (if (= (get raw-message "sender") "human") :human :assistant)
   :content-blocks (normalize-chat-content (get raw-message "content" []))})

(defn normalize-conversation [raw-conversation]
  {:id         (get raw-conversation "uuid")
   :title      (get raw-conversation "name")
   :created-at (get raw-conversation "created_at")
   :updated-at (get raw-conversation "updated_at")
   :summary    (get raw-conversation "summary")
   :messages   (->> (get raw-conversation "chat_messages" [])
                    (map normalize-chat-message))})

(defn parse-conversations-json [file-path]
  (let [raw (json/parse-string (slurp (fs/file file-path)))]
    (map normalize-conversation raw)))

(defn parse-conversations-zip [zip-path]
  (with-open [zf (java.util.zip.ZipFile. (fs/file zip-path))]
    (let [entry (.getEntry zf "conversations.json")
          raw   (json/parse-stream (io/reader (.getInputStream zf entry)))]
      (doall (map normalize-conversation raw)))))

(defn -main [& args]
  (let [path (first args)]
    (when-not path
      (println "Usage: parse_chat_json.clj <conversations.json or export.zip>")
      (System/exit 1))
    (let [conversations (if (clojure.string/ends-with? path ".zip")
                          (parse-conversations-zip path)
                          (parse-conversations-json path))]
      (doseq [conv (take 1 conversations)]
        (println (str "Conversation: " (:title conv)))
        (println (str "  id:         " (:id conv)))
        (println (str "  created-at: " (:created-at conv)))
        (println (str "  messages:   " (count (:messages conv))))
        (doseq [msg (take 3 (:messages conv))]
          (prn msg))))))

(when (= *file* (System/getProperty "babashka.file"))
  (apply -main *command-line-args*))
