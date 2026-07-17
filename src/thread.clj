#!/usr/bin/env bb

(ns thread
  "Shared core: thread normalized records into conversation order.

  Both adapters (Code JSONL, Chat export) normalize their raw input into the
  same record shape — a map with :id, :parent-id, :timestamp, :role, and
  :content-blocks — and then hand the sequence to `thread-records` here. This
  namespace knows nothing about JSONL or export ZIPs; it operates purely on the
  normalized shape, which is what lets one threading implementation serve both
  adapters.

  ------------------------------------------------------------------------------
  WHAT THREADING IS AND WHY IT EXISTS
  ------------------------------------------------------------------------------

  A transcript is not stored in conversation order. Each message carries its own
  :id and a :parent-id pointing at the message it replied to. The true order of
  the conversation is the order you get by starting at the root (the message with
  no parent) and walking the chain of replies. File order *usually* matches this,
  but it is not guaranteed — and where it diverges, trusting file order produces
  output that reads as coherent prose while being subtly mis-sequenced. Threading
  by :parent-id is what makes the order correct rather than merely plausible.

  ------------------------------------------------------------------------------
  THE PARENT-MAP (here: `children-by-parent`)
  ------------------------------------------------------------------------------

  The central data structure is a map from a parent's :id to the list of records
  that name it as their :parent-id, in file order. Concretely:

    {nil          [root-record]
     \"id-of-root\" [first-reply second-reply]
     \"id-of-first\" [...]
     ...}

  Looking up any :id in this map yields that message's direct children, already
  in the order they appeared in the file. The walk (below) uses this to descend
  from each root through every reply.

  ------------------------------------------------------------------------------
  THE ROOT SENTINEL
  ------------------------------------------------------------------------------

  A root is a message with no parent. The two source formats mark this
  differently, and each adapter normalizes its own marker to the SAME normalized
  form before reaching here: a root record has :parent-id equal to nil.

    - Code JSONL: the root's `parentUuid` is JSON null, which the Code adapter
      carries through as nil. So roots land under the nil key directly.

    - Chat export: the root's `parent_message_uuid` is the literal sentinel
      string \"00000000-0000-4000-8000-000000000000\". The Chat adapter rewrites
      that sentinel to nil during normalization, so by the time records reach
      this namespace, Chat roots also sit under the nil key.

  This is why threading does not need to know which adapter produced the records:
  both dialects of \"this is a root\" have already been collapsed to :parent-id nil.

  ------------------------------------------------------------------------------
  HOW A MULTI-CONVERSATION FILE IS WALKED
  ------------------------------------------------------------------------------

  A single file may contain more than one root — more than one independent
  conversation chain. `children-by-parent` collects ALL nil-parent records under
  the nil key, so `roots` may be a list of several. Each root begins its own
  depth-first descent through its replies, and the roots are processed in file
  order. The result is every chain laid out end to end, in the order its root
  first appeared.

  Two correctness guards:

    1. `seen` tracks every :id already emitted, so a record is never visited
       twice even if the parent links form a cycle or a diamond.

    2. Orphans — records unreachable from any root, e.g. because their parent
       chain is broken — are appended at the end in original file order rather
       than silently dropped. Nothing in the input is lost.

  If there is no root at all (no nil-parent record), the chain cannot be
  established, so the original file order is returned unchanged. This mirrors the
  Python oracle's fallback and keeps a malformed or partial export legible
  instead of empty.")

(defn- index-children-by-parent
  "Build the parent-map: :parent-id -> vector of child records in file order.

  Root records (those with :parent-id nil) collect under the nil key; every
  other record collects under its parent's :id. Order within each child list is
  the order the records arrived in, which is what preserves file order for
  siblings and for the orphan fallback."
  [records]
  (reduce (fn [acc record]
            (update acc (:parent-id record) (fnil conj []) record))
          {}
          records))

(defn- walk-from-root
  "Depth-first traversal from a single root, accumulating records in
  conversation order.

  Takes the parent-map, the current node, and the running [visited-set ordered]
  accumulator; returns the updated accumulator. A node already in the visited set
  is skipped (cycle/diamond guard); otherwise it is appended to `ordered`, marked
  visited, and each of its children is walked left to right."
  [children-by-parent node [visited ordered :as accumulator]]
  (let [node-id (:id node)]
    (if (contains? visited node-id)
      accumulator
      (reduce (fn [acc child]
                (walk-from-root children-by-parent child acc))
              [(conj visited node-id) (conj ordered node)]
              (get children-by-parent node-id)))))

(defn- append-orphans
  "Append any records not reached by the root walks, in original file order.

  A record is an orphan when its :id never entered the visited set — its parent
  chain does not trace back to any root. Appending rather than dropping
  guarantees the output contains every input record."
  [records [visited ordered]]
  (->> records
       (remove #(contains? visited (:id %)))
       (into ordered)))

(defn thread-records
  "Linearize normalized records into conversation order.

  Builds the parent-map, walks each root (records with :parent-id nil) depth
  first in file order, then appends any orphans. When no root exists, returns the
  records in their original file order unchanged — the chain cannot be
  reconstructed, so file order is the honest fallback.

  Input and output are sequences of the normalized record shape; this function
  neither inspects nor alters :content-blocks."
  [records]
  (let [children-by-parent (index-children-by-parent records)
        roots (get children-by-parent nil)]
    (if (empty? roots)
      records
      (->> roots
           (reduce (fn [accumulator root]
                     (walk-from-root children-by-parent root accumulator))
                   [#{} []])
           (append-orphans records)))))
