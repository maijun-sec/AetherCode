#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: the descriptions this repository ships must be TRUE.

★ WHY THIS GATE EXISTS ★
The peer blog's task-decomposition article names a class of defect it calls
"description debt": a comment (or a description) states something the code
does not do, and NOTHING turns red when that becomes true.  It gave three
instances, and all three were real in this repository:

  1. ``PlanClassifier``'s class javadoc credited a UI-side plan panel with
     adapting its plan to the SDK's shape -- and that panel belonged to the
     OLD Java TUI, which the Node TUI replaced, so it is not in the tree
     and not even in this repository's git history (that starts at
     "Initial commit: AetherCode v0.2.65").  The comment described a
     behaviour that did not exist.  AND the truth was stronger than that:
     the classifier had NO production caller at all.  ⇒ ★ **R488 retired
     that class** (the surface itself was the defect) ⇒ ⇒ the "no
     production caller" claim moved to ``Intent.isConfident``, whose
     javadoc said the same thing.  ★ R491 renamed that accessor
     (``hasDomainSignal``) and gave it a production READER, so the
     sentence it carried became false and the description had to drop
     it -- and the table's last subject went with it.  ⇒ ⇒ a table with
     no subject is a table nobody maintains, so rule 3b below asks the
     OTHER question: a file that carries the phrase must be IN this
     table, or the claim is unchecked and the gate says so.
  2. ``WorkflowEval``'s class javadoc credited the planning layer with
     producing plan graphs -- but ``GlobalPlan`` is a FLAT LIST of steps
     with no edges; the graph shape lives in ``WorkflowEval``'s own
     ``Workflow`` value.
  3. The tool and CLI descriptions opened with "Prior round:" -- a
     development marker that means nothing to the model that reads a tool
     description, and nothing to a user reading ``--help``.

⇒ This gate checks the DESCRIPTIONS, in four sections:

  1. **no description string carries development history** -- a chronology
     marker inside a string literal is archaeology where the reader needs
     the behaviour.  (The history belongs in a comment.)
  2. **the known-false claims are gone, and the authoritative descriptions
     state the truth** -- exact strings, because a parser that tried to
     understand English claims would be a second, worse source of truth.
  3. **a description that claims "no production caller" is checked against
     the code** -- the claim has to be TRUE, not just written down.
  4. **a pointer must point at something the reader can find** -- a model
     visible paragraph may not send the model to a place for a schema,
     because the prompt carries no schema anywhere (R408).

★ AND THE INSTRUMENT HAS TO SEE WHOLE SENTENCES ★ the system prompt is
written in Java TEXT BLOCKS, and a scanner that pairs quotes two by two
chops every text block into fragments.  The model face was therefore
measured in pieces, and a rule about whole sentences was blind to it.
The Java scanner now reads a text block as the one literal it is, and
the self-check proves it. ★

★ WHY THE COMMENTS ARE STRIPPED FIRST ★ history in a COMMENT is history
(allowed, and often the right place for it).  What matters is what a
STRING LITERAL carries, and what a javadoc ASSERTS.  Section 1 therefore
looks at string literals with the comments removed; section 2 looks at the
whole file, because a false sentence may not survive even as a quotation.

★ THREE STATES, NOT TWO ★  ``0`` OK, ``1`` BROKEN, ``2`` NOT MEASURED (a
file could not be read -- that is not a pass).

★ IT REPORTS HOW MANY IT CHECKED ★ a gate that cannot say "I measured N
things" may be measuring nothing.

Usage:
    python -B scripts/check-description-truth.py [--root <repo>]
    python -B scripts/check-description-truth.py --reverse
Exit code: 0 / 1 / 2
"""
# Copyright (c) 2026 maijun
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to deal
# in the Software without restriction, including without limitation the rights
# to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
# copies of the Software, and to permit persons to whom the Software is
# furnished to do so, subject to the following conditions:
#
# The above copyright notice and this permission notice shall be included in all
# copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

import argparse
import bisect
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_HERE = Path(__file__).resolve().parent
_ROOT = _HERE.parent

SDK = "aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk"
ORCH = "aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration"
CORE = "aethercode/aethercode-core/src/main/java/org/aethercode/core"

# ★ R488: ``PlanClassifier`` is GONE ★ the class was retired (it was the Java
# TUI's companion and had no production caller), so it can no longer be the
# subject of any rule here.  The "no production caller" MECHANISM stays — it
# is a general rule — and its live subject became ``Intent.isConfident`` —
# and R491 gave THAT accessor a production reader (and renamed it
# ``hasDomainSignal``), so the subject is gone too.  ★ Rule 3b below
# replaces it: a file that carries the phrase must be IN the table.
PLAN_EXECUTOR = SDK + "/PlanExecutor.java"
DAG_PLAN = SDK + "/DagPlan.java"
INTENT_CLASSIFIER = CORE + "/intent/IntentClassifier.java"
WORKFLOW_EVAL = ORCH + "/verifier/WorkflowEval.java"
PERMISSION = "aethercode/aethercode-permission/src/main/java/org/aethercode/permission"
PERMISSION_POLICY = PERMISSION + "/ProjectPermissionPolicy.java"
PERMISSION_PROMPTER = PERMISSION + "/ToolPermissionPrompter.java"
# R504: the three files whose comments named a compaction path that does
# NOT run (the AutoCompact / AutoCompactAdapter / CompactGate family has
# no production construction site).
COMPACT_MODULE = "aethercode/aethercode-compact/src/main/java/org/aethercode/compact"
AUTO_COMPACT = COMPACT_MODULE + "/AutoCompact.java"
AUTO_COMPACT_ADAPTER = COMPACT_MODULE + "/AutoCompactAdapter.java"
COMPACT_GATE = COMPACT_MODULE + "/CompactGate.java"
COMPACT_METHODS = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/"
                   "protocol/methods/CompactMethods.java")
ENGINE_JAVA = ("aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/"
               "AetherCodeEngine.java")

# R505: the write vocabulary (the key the write TOOL reads) and the hook
# timeout wording -- two places where a sentence could go back to saying
# something the code does not do.
WRITE_GUARD_HOOK = ("aethercode/aethercode-hooks/src/main/java/org/aethercode/hooks/"
                    "builtin/WriteExistingFileGuardHook.java")
HOOK_REGISTRY = "aethercode/aethercode-hooks/src/main/java/org/aethercode/hooks/HookRegistry.java"
AETHERCODE_METHODS = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/"
                      "protocol/methods/AetherCodeMethods.java")

# ---------------------------------------------------------------- section 1
# A chronology marker inside a STRING LITERAL.  Comments are stripped first,
# so "Prior round:" in a code comment is fine -- it is history where history
# belongs.  In a description string it is noise the reader has to skip.
CHRONOLOGY_MARKERS = [
    "Prior round",
    "prior round",
    "in an earlier round",
    "in a previous round",
    "as of round",
    # ★ THE SAME MARKER, IN CHINESE ★ this repository's log strings carried
    #   a machine translation of "prior round" (the phrase "corresponds to
    #   history round").  It sat in 27 production log strings AND in one
    #   MODEL-VISIBLE system prompt -- and an English-only marker list could
    #   not see it, so the gate was claiming a wider coverage than it had.
    #   ★ The list stays TIGHT: "the previous turn" (the phrase for the
    #   previous conversation turn) is a legitimate wording, so it is NOT a
    #   marker. ★
    "对应历史 round",
    "对应历史",
    "历史 round",
]

# ---------------------------------------------------------------- section 1b
# A description that OPENS with an internal round number is the same defect
# as a chronology marker in a different costume: the reader -- the model
# that reads a tool schema, a user reading --help -- cannot look up R362,
# and a leading "R362: ..." reads as if the round number were part of the
# behaviour ("R80a: number of identical high-risk tool calls").
#
# ★ A LOG LINE IS A DIFFERENT THING ★ a log line's reader is a
# developer with the repository in front of them, and "R271: pgid group-kill
# unavailable" is a POINTER -- it says which change is responsible.  The
# marker "Prior round" was information-free, which is why it went
# everywhere; "R271" is information, so it stays in the log.  The
# difference is measured, not assumed: a literal is a log line when the
# statement it belongs to opens a logger call.
#
# ★ AND AN INTERNAL ENGINEERING NOTE IS A DIFFERENT THING AGAIN
# ★ this repository declares the panel-intent registry's `gapNote`
# to be internal: aethercode-tui/scripts/test/r362-panel-intents.test.mjs
# asserts that a gapNote SHOULD cite the round that found the gap (it is
# the audit trail) while a panel title may not.  Those literals are
# exempt, and the exemption is the repository's own declaration -- not
# this gate's taste.
ROUND_OPENING = re.compile(r"^\s*R\d+[a-z]?\s*[:\uff1a]")

# ★ THE DESCRIPTION FACES ★ every face where a reader (the
# model, or a user) reads the string.  A face that never matches is a face
# that measures nothing while looking like it measured everything -- so
# the prefix carries no leading slash: the repo-relative path of a file at
# the repository root starts with its first path segment.
MODEL_FACES = (
    "aethercode/aethercode-tools/src/main/",
    "aethercode/aethercode-prompts/src/main/",
)
USER_FACES = (
    "aethercode/aethercode-cli/src/main/",
    "aethercode-tui/src/",
    "aethercode-desktop/src/",
    "aethercode-desktop/src-tauri/src/",
    "aethercode-memory/src/",
)

# the logger shapes this repository actually uses
JAVA_LOG_CALL = re.compile(r"\b(?:LOG|logger|LOGGER)\s*\.\s*(?:trace|debug|info|warn|error)\s*\(")
RUST_LOG_CALL = re.compile(r"\blog::(?:trace|debug|info|warn|error)!\s*\(")
TS_LOG_CALL = re.compile(r"\bconsole\s*\.\s*(?:log|info|warn|error|debug)\s*\(")

# a `key:` / `key =` line -- how the internal-note exemption is found
KEY_LINE = re.compile(r"^\s*([A-Za-z_$][\w$]*)\s*[:=]")


def face_of(rel):
    """The face a production file belongs to, or None (not a description face)."""
    for f in MODEL_FACES:
        if f in rel:
            return "model"
    for f in USER_FACES:
        if f in rel:
            return "user"
    return None


def statement_segment(src, off, spans):
    """The text of the statement the literal at ``off`` belongs to.

    Walks backwards over the source, stepping over whole literals (so a
    ';' inside a string is not mistaken for a statement boundary), and
    stops at the previous ';', '{' or '}'.

    ★ THE SPAN LOOKUP IS A BINARY SEARCH ★ a linear scan
    per step would be quadratic in the file size, and this gate runs on
    every production source in the repository.
    """
    starts = [s for s, _e in spans]
    ends = [e for _s, e in spans]
    i = off - 1
    while i >= 0:
        k = bisect.bisect_right(starts, i) - 1
        if k >= 0 and i < ends[k]:
            i = starts[k] - 1
            continue
        if src[i] in ";{}":
            break
        i -= 1
    return src[i + 1:off]


def is_log_literal(src, off, spans, lang):
    """True when the literal at ``off`` is an argument of a logger call."""
    seg = statement_segment(src, off, spans)
    if lang == "rust":
        return bool(RUST_LOG_CALL.search(seg))
    if lang == "ts":
        return bool(TS_LOG_CALL.search(seg))
    return bool(JAVA_LOG_CALL.search(seg))


def is_internal_note(lines, line_no):
    """True when the literal on ``line_no`` is the value of an internal field.

    The nearest `key:` / `key =` line above the literal decides.  This
    repository's declared internal field is `gapNote` (see above).
    """
    for ln in range(line_no, max(-1, line_no - 80), -1):
        m = KEY_LINE.match(lines[ln])
        if m:
            return m.group(1) in INTERNAL_NOTE_KEYS
        stripped = lines[ln].strip()
        if stripped.endswith(";") or stripped.endswith("}"):
            return False
    return False


# ---------------------------------------------------------------- section 2
# (file, exact string that must not appear anywhere in that file -- not even
# as a quotation, because a gate that lets the false sentence be quoted is
# a gate that can be satisfied by moving the lie into a footnote).
FORBIDDEN = [
    (PLAN_EXECUTOR, "{@link StructuredPlan}",
     "it links to a plan type that does not exist any more (javadoc cannot resolve it)"),
    (DAG_PLAN, "{@code StructuredPlan}",
     "it compares against a plan type that does not exist any more"),
    (WORKFLOW_EVAL, "produces plan graphs",
     "it credits the planning layer with producing graphs; the planning layer "
     "produces a flat step list and the graph is this evaluator's own value"),
    (PERMISSION_POLICY, "may be null -> ask is auto-denied",
     "the policy ALLOWS the call when there is no prompter (see resolveAsk) -- a "
     "comment that claims the opposite sends the reader into a safety decision on a "
     "false premise"),
    (PERMISSION_PROMPTER, "surfaces a deny to the orchestrator for everything else",
     "the policy ALLOWS the call when there is no prompter (see resolveAsk) -- the "
     "claim that a missing prompter denies the mutating calls is the opposite of what "
     "the code does"),
    (INTENT_CLASSIFIER, "NO PRODUCTION CALLER",
     "R491 gave the accessor a production reader (the verdict-level answer is built "
     "on it), so the sentence that said 'nobody calls this' is FALSE now -- and a "
     "false sentence about a reader is worse than no sentence at all"),
    # --- R504: the compaction family that is NOT on the live path -------
    # The engine builds StructuredCompactor8 / StructuredCompactor wrapped
    # in a SlidingWindowCompactor.  The AutoCompact / AutoCompactAdapter /
    # CompactGate family has ZERO production construction sites, so a
    # comment that points a reader at it sends them to a path that does
    # not run.
    (ENGINE_JAVA, "build an AutoCompact wrapped in AutoCompactAdapter",
     "the default-build block builds a StructuredCompactor8 (or "
     "StructuredCompactor) wrapped in a SlidingWindowCompactor -- the "
     "AutoCompact / AutoCompactAdapter pair has no production construction "
     "site, so the comment pointed at a path that does not run"),
    (ENGINE_JAVA, "AutoCompact.DEFAULT_EFFECTIVE_CAP_TOKENS",
     "the default cap lives in CompactConfig.DEFAULT_EFFECTIVE_CAP_TOKENS "
     "(aethercode-core, which every reader depends on); the orphan's copy "
     "was a second copy of one number"),
    (AUTO_COMPACT, "via {@link CompactGate#spliceSummary}",
     "CompactGate has no production construction site, so the javadoc "
     "pointed the caller at a path that does not run"),
    (COMPACT_METHODS, "and {@link CompactGate}",
     "the compactor this class talks about is the StructuredCompactor8 "
     "chain; CompactGate has no production construction site"),
    # --- R505: ONE VOCABULARY FOR A WRITE, ONE STORY FOR A TIMEOUT -------
    # The write TOOL reads `mode` (the values overwrite / append, since
    # R720).  The guard that stands in front of it read a boolean
    # `overwrite` that the tool's schema never declared, and its refusal
    # message taught the model that key -- so the "correct" retry could
    # not reach the state the message promised.
    (WRITE_GUARD_HOOK, "overwrite: true",
     "the write tool reads `mode`, not a boolean `overwrite` -- the refusal "
     "message taught the model a parameter the tool does not read"),
    (AETHERCODE_METHODS, "overwrite=true",
     "the write tool reads `mode`, not a boolean `overwrite`"),
    # With fail-closed on (the default) a kind that can refuse REFUSES the
    # call -- the chain does not move on.  The javadoc said the opposite
    # for every kind, so a reader of that sentence expected fail-open.
    (HOOK_REGISTRY, "and the chain moves on",
     "a kind that can refuse (see canRefuse) refuses the call when "
     "fail-closed is on -- the chain does not move on"),
]

# (file, phrase the authoritative description must contain)
REQUIRED = [
    (PLAN_EXECUTOR, "IS GONE",
     "the plan type it used to link is gone, and the description has to say so"),
    (DAG_PLAN, "IS GONE",
     "the plan type it used to contrast with is gone, and the description has to say so"),
    (WORKFLOW_EVAL, "DOES NOT PRODUCE PLAN GRAPHS",
     "the planning layer produces a flat step list, and the description has to say so"),
    (PERMISSION_POLICY, "NO PROMPTER",
     "what happens when there is nobody to ask is the one thing a reader of this "
     "class cannot guess -- the description has to say it"),
    (PERMISSION_PROMPTER, "EVERY CALL IS ALLOWED",
     "the no-prompter default is the dangerous one, so the description has to state "
     "it instead of implying the opposite"),
    # --- R507: the two layers of a hook timeout must BOTH be stated ------
    # The overrunning hook is ABANDONED -- the registry stops waiting and
    # discards the verdict -- and the CHAIN only carries on in the skip
    # case; in the refuse case it stops at the refusal.  A description that
    # states one layer and drops the other is the shape this round started
    # from: the peer read the old sentence as "the chain moves on", and for
    # a kind that can refuse it does not.
    (HOOK_REGISTRY, "the registry stops waiting for",
     "the hook-level half of the timeout story -- the registry stops WAITING "
     "for an overrunning hook and discards its verdict; without it the reader "
     "cannot tell that a late verdict is discarded rather than honoured"),
    (HOOK_REGISTRY, "the hooks after it are not run",
     "the call-level half -- a kind that can refuse STOPS the chain at the "
     "refusal; without it the reader expects the chain to carry on"),
]


# ---------------------------------------------------------------- section 2b
# ★ R507: A CLAIM THAT THE CODE HAS TO BACK UP ★ section 2's FORBIDDEN table
# is unconditional -- the sentence must never be there.  But some sentences
# are true only as long as the code keeps doing what they say, and for those
# the FORBIDDEN table is the wrong shape: it would forbid a true sentence
# for ever, and it would NOT notice the day the code changed underneath it.
#
# ★ THE HOOK TIMEOUT IS THE SHAPE ★ the class javadoc of HookRegistry used to
# say the overrunning hook's future "is cancelled so its result is
# discarded".  Nothing cancels it: CompletableFuture.get(timeout, unit)
# throws a TimeoutException and leaves the future alone, and the hooks
# module cancels nothing at all.  So the sentence was false -- and false in
# the direction that matters, because "abandoned" and "cancelled" are two
# different promises: one says "we stop waiting", the other says "the work
# stops too".  => ⇒ the rule here is a RELATIONSHIP, not a list of strings.
#
# ★ AND THE RELATIONSHIP IS BIDIRECTIONAL ★ the description must not claim a
# behaviour the code does not have, AND the code must not acquire a
# behaviour the description does not mention -- the second direction is what
# catches a behaviour change that leaves the sentence behind.
#
# ★ THE PREDICATE IS ANCHORED IN THE FUNCTION BODY ★ "the file mentions
# cancel" would be satisfied by another class cancelling another future.
# The claim is about runAll, so the measurement is about runAll.
CODE_BACKED_CLAIMS = [
    {
        "file": HOOK_REGISTRY,
        # the phrase the description carries WHEN IT MAKES THE CLAIM
        "claim": "its future is cancelled",
        # what the code does, read out of the function body
        "behaviour": "cancels the hook's future",
        "predicate": "hook_registry_cancels_the_hook_future",
        "why": "an overrunning hook is ABANDONED -- the registry stops waiting "
               "for it and discards the verdict it eventually produces.  "
               "Nothing cancels the hook's future (CompletableFuture.get with "
               "a timeout throws and leaves it alone, and a CompletableFuture "
               "cannot be interrupted anyway), so the hook's own work may "
               "still be running in the background after the deadline",
    },
]

CODE_BACKED_PREDICATES = {}


def java_method_body(text: str, name: str):
    """The body of the first method called ``name``, or None.

    ★ THE COMMENTS ARE STRIPPED FIRST ★ so that a mention of the method
    in a javadoc cannot be mistaken for its declaration, and so that a
    TODO inside the body cannot be mistaken for a behaviour.
    """
    stripped = strip_comments(text)
    m = re.search(r"\b" + re.escape(name) + r"\s*\([^)]*\)\s*\{", stripped)
    if not m:
        return None
    brace = stripped.index("{", m.end() - 1)
    end = _matching_brace(stripped, brace)
    if not end:
        return None
    return stripped[brace:end]


def hook_registry_cancels_the_hook_future(text: str) -> bool:
    """True when HookRegistry.runAll cancels the hook's future.

    ★ THE CLAIM IS ABOUT runAll, SO THE MEASUREMENT IS ABOUT runAll ★
    a predicate that scanned the whole file would be satisfied by
    TodoContinuationHook cancelling its own ScheduledFuture -- a different
    object in a different class.
    """
    body = java_method_body(text, "runAll")
    if body is None:
        return False
    return bool(re.search(r"\.cancel\s*\(", body))


CODE_BACKED_PREDICATES["hook_registry_cancels_the_hook_future"] = \
    hook_registry_cancels_the_hook_future

# ---------------------------------------------------------------- section 3
# (file that makes the claim, class name, the phrase that carries the claim)
# If the description says "no production caller", the CODE has to agree.
#
# ★ R491: THE TABLE FOLLOWS THE TREE ★ its only subject was
# ``Intent.isConfident`` -- and R491 gave that accessor a production
# reader (the verdict-level answer is built on it), so the sentence it
# carried became FALSE and the description had to drop it.  => ⇒ a table
# with no subject is a table nobody maintains, so rule 3b below asks the
# OTHER question: a file that carries the phrase must be IN this table,
# or the claim is unchecked and the gate says so.
NO_CALLER_CLAIMS = []

# Exemptions: exact strings allowed to stay, with the reason.  An exemption
# that no longer applies is STALE and turns the gate red.
EXEMPTIONS = {
    # "": ""
}

# ★ THE INTERNAL-NOTE FIELDS ★ the object fields this
# repository declares INTERNAL: their text is an engineering record, not
# user-facing copy, so it may cite the round that produced it.
INTERNAL_NOTE_KEYS = ("gapNote",)


# ---------------------------------------------------------------- section 4
# ★ A POINTER MUST POINT AT SOMETHING THE READER CAN FIND ★
#
# The peer blog's tool-calling article named one defect of this shape, and
# it was real: the system prompt told the model to read the per-tool JSON
# schema "in the "Tools" section below" -- and the prompt renders NO schema
# anywhere.  R408 had removed the schema copy from the prompt (a second,
# STALE copy of what the API call already carries), but the POINTER to it
# stayed behind.  So the model was sent to a place where there was nothing.
#
# ★ WHY THE RULE IS ABOUT A PROMISE, NOT ABOUT A NAME ★ a pointer to a
# section is fine -- the prompt points at its own "Tools" section and at
# its own "Workflow section" on purpose.  What is not fine is a pointer
# that PROMISES a schema.  The promise is what sends the model looking,
# and the promise is false. ★
#
# ★ AND THE PREMISE IS CHECKED, NOT ASSUMED ★ the rule's reason is "the
# prompt carries no schema" -- so the gate also checks that reason.  If
# the prompt ever does carry a schema, the premise check goes red and the
# rule has to be revisited, instead of quietly going on forbidding
# something that is now true. ★
PROMPT_FACE = "aethercode/aethercode-prompts/src/main/"

# a schema mention
SCHEMA_WORD = re.compile(r"\bschemas?\b", re.I)

# the ANCHOR of a pointer into the prompt: the word "section", or the
# phrase "of/in this prompt".  ★ The anchor is the word itself, not the
#   whole phrase around it -- a greedy phrase would start metres away and
#   the distance to the schema would be measured from the wrong place. ★
POINTER_ANCHOR = re.compile(r"\bsection\b|\b(?:of|in)\s+this\s+prompt\b", re.I)

# ★ HOW CLOSE IS "CLOSE" ★ a schema mention and a pointer into the prompt
#   within this many characters of each other are one claim: "the schema
#   is over there".  ★ Measured over every production Java literal
#   (1444 files, 32741 paragraphs): 24 paragraphs mention a schema, and
#   ZERO of them have a pointer anywhere near one -- so the distance
#   threshold is free, and the rule can afford to be generous. ★
PROXIMITY = 60


def schema_pointer_hit(flat):
    """The (gap, schema, anchor) of a schema mentioned next to a pointer.

    Returns None when the paragraph does not make that claim.

    ★ WHY PROXIMITY, NOT A PATTERN ★ the first shape of this rule was
    "the pointer introduces the schema" ("... section below FOR THE
    per-tool JSON schema").  ★ The reverse check caught that it missed
    the other order ("Re-read the tool SCHEMA in the "Tools" section")
    -- a rule that only knows one word order is a rule that misses half
    the ways a sentence is written. ★
    """
    best = None
    for sm in SCHEMA_WORD.finditer(flat):
        for am in POINTER_ANCHOR.finditer(flat):
            gap = max(am.start() - sm.end(), sm.start() - am.end())
            if gap <= PROXIMITY and (best is None or gap < best[0]):
                best = (gap, sm.group(0), am.group(0))
    return best


# the fields that make a JSON Schema a JSON Schema
JSON_SCHEMA_MARKERS = ('"properties"', '"required"', '"$schema"',
                       '"additionalProperties"', '"type": "object"')


# ------------------------------------------------------------------ helpers
def strip_comments(src: str) -> str:
    """Remove block and line comments, leaving string literals alone.

    ★ JAVA TEXT BLOCKS ★ a text block (three double quotes) is ONE
    literal, and its content may contain quotes, ``//`` and ``/*``.
    A scanner that flips its "in a string" flag on every quote chops a
    text block into fragments -- and a rule that reads whole sentences
    then cannot see the text block at all.  That is not a detail: the
    system prompt is written ENTIRELY in text blocks, so the scanner
    used to see the prompt in pieces, and a phrase-level rule over the
    model face was blind to every sentence that happened to contain a
    quote.  ★
    """
    out = []
    i = 0
    n = len(src)
    in_line = False
    in_block = False
    in_str = False
    in_chr = False
    in_text = False
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if in_text:
            # inside a text block everything is content -- including
            # quotes and anything that looks like a comment marker.
            if c == '"' and nxt == '"' and src[i + 2:i + 3] == '"' \
                    and (i == 0 or src[i - 1] != '\\'):
                out.append('"""')
                i += 3
                in_text = False
                continue
            out.append(c)
            i += 1
            continue
        if in_line:
            if c == "\n":
                in_line = False
                out.append(c)
            else:
                out.append(" ")
            i += 1
            continue
        if in_block:
            if c == "*" and nxt == "/":
                in_block = False
                out.append("  ")
                i += 2
                continue
            out.append("\n" if c == "\n" else " ")
            i += 1
            continue
        if in_str:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == '"':
                in_str = False
            i += 1
            continue
        if in_chr:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == "'":
                in_chr = False
            i += 1
            continue
        if c == "/" and nxt == "*":
            in_block = True
            out.append("  ")
            i += 2
            continue
        if c == "/" and nxt == "/":
            in_line = True
            out.append("  ")
            i += 2
            continue
        if c == '"':
            # ★ a text block opener is THREE quotes ★
            if nxt == '"' and src[i + 2:i + 3] == '"':
                in_text = True
                out.append('"""')
                i += 3
                continue
            in_str = True
            out.append(c)
            i += 1
            continue
        if c == "'":
            in_chr = True
            out.append(c)
            i += 1
            continue
        out.append(c)
        i += 1
    return "".join(out)


def string_literals(src: str):
    """Yield (offset, literal_text, end_offset) for every string literal.

    ★ WHY THE END OFFSET IS PART OF THE YIELD ★ the caller
    has to know where the literal STOPS, not only where it starts: to
    tell a log line from a description it walks backwards over the
    statement, and must not mistake a ';' inside a string for a
    statement boundary.  One scanner, one truth -- a second scanner that
    computed only the start would be a second copy of this one. ★

    ★ JAVA TEXT BLOCKS ARE ONE LITERAL ★ a text block (three double
    quotes) is a single string whose content may hold quotes.  Pairing
    quotes two by two chopped every text block into fragments, which is
    why the model face (the system prompt is written in text blocks)
    was measured in pieces. ★
    """
    i = 0
    n = len(src)
    while i < n:
        if src.startswith('"""', i):
            j = i + 3
            while j < n:
                if src.startswith('"""', j) and src[j - 1] != '\\':
                    break
                j += 1
            yield i, src[i + 3:j], j + 3
            i = j + 3
            continue
        if src[i] == '"':
            j = i + 1
            buf = []
            while j < n:
                if src[j] == "\\" and j + 1 < n:
                    buf.append(src[j + 1])
                    j += 2
                    continue
                if src[j] == '"':
                    break
                buf.append(src[j])
                j += 1
            yield i, "".join(buf), j + 1
            i = j + 1
            continue
        i += 1


def main_java_files(root: Path):
    """Yield (repo-relative path, path) for every PRODUCTION java source.

    ★ src/test IS NOT PRODUCTION ★ a string in a test never reaches the
    model or the user, and a test file may legitimately quote a description
    verbatim while checking it.  Counting those would make section 1 (and
    section 3's "who calls it") measure the wrong population.
    """
    base = root / "aethercode"
    for dirpath, dirnames, filenames in os.walk(base):
        dirnames[:] = [d for d in dirnames if d != "target"]
        if os.sep + "src" + os.sep + "main" + os.sep not in dirpath + os.sep:
            continue
        for name in filenames:
            if name.endswith(".java"):
                p = Path(dirpath) / name
                yield str(p.relative_to(root)).replace("\\", "/"), p


def read(path: Path):
    """Returns (text, error).  Exactly one of the two is None."""
    try:
        return path.read_text(encoding="utf-8"), None
    except OSError as exc:
        return None, str(exc)


# ------------------------------------------------------------- the other faces
# ★ A RULE ABOUT WHAT A READER SEES HAS TO COVER EVERY FACE A READER CAN
#   SEE. ★ The Java sources are not the only one: the desktop's Rust side
#   writes log lines into the very file the user opens when something goes
#   wrong, and the TypeScript side carries the desktop / TUI text.  A gate
#   that measures only Java measures HALF the product -- and a half-measured
#   face is a face that rots.
TS_ROOTS = ("aethercode-desktop/src", "aethercode-tui/src", "aethercode-memory/src")
RUST_ROOTS = ("aethercode-desktop/src-tauri/src",)
TS_TEST_SUFFIXES = (".test.ts", ".test.tsx", ".spec.ts", ".spec.tsx")
SKIP_DIRS = ("node_modules", "dist", "target", "build", "__tests__", ".git")

_RUST_CHAR = re.compile(r"'(\\.|[^\\'\n])'")
_RUST_RAW = re.compile(r'r(#*)"')
_CFG_TEST = re.compile(r"(?m)^[ \t]*#\[cfg\(test\)\][ \t]*$")

# a '/' that starts a REGEX literal (rather than a division): the previous
# significant character is one of these
_REGEX_PRECEDERS = set("(,=:[!&|?{};+-*%~^<>")


def _read_quoted(src, i, quote):
    """Return (index_after_the_literal, literal_text) for the quote at i.

    A literal that is not closed before the end of its line is reported as
    unterminated: the text is returned, the index stops at the newline, and
    the caller decides whether to use it.  ★ Bounding the scan matters: a
    stray apostrophe must not swallow the rest of the file. ★
    """
    n = len(src)
    j = i + 1
    buf = []
    while j < n:
        ch = src[j]
        if ch == "\\" and j + 1 < n:
            buf.append(src[j + 1])
            j += 2
            continue
        if ch == quote:
            return j + 1, "".join(buf), True
        if ch == "\n" and quote != "`":
            return j, "".join(buf), False
        buf.append(ch)
        j += 1
    return j, "".join(buf), False


def tsrs_literals(src, lang):
    """Yield (offset, literal_text) for every string literal in a TS / Rust file.

    ★ This is a hand-written scanner, so it carries its own self-check (see
    self_check) -- the house rule is: measure a language's shape with that
    language's own parser, or give your own scanner a self-check. ★

    Handles: "..." with backslash escapes; '...' (a TypeScript string; in Rust
    only a CHAR literal -- one character or one escape -- otherwise the quote
    is a LIFETIME, e.g. &'a str); `...` (a TypeScript template); the Rust raw
    forms r"..." / r#"..."#; and a TypeScript regex literal, whose body may
    hold a quote that must not open a string.
    """
    i = 0
    n = len(src)
    prev_significant = ""
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""

        if c == "/" and nxt == "/":
            j = src.find("\n", i)
            i = n if j < 0 else j
            continue
        if c == "/" and nxt == "*":
            j = src.find("*/", i + 2)
            i = n if j < 0 else j + 2
            continue
        if c == "/" and (not prev_significant or prev_significant in _REGEX_PRECEDERS):
            # a regex literal: skip to its closing slash on the same line
            j = i + 1
            closed = False
            while j < n and src[j] != "\n":
                if src[j] == "\\":
                    j += 2
                    continue
                if src[j] == "/":
                    j += 1
                    closed = True
                    break
                j += 1
            if closed:
                i = j
                prev_significant = "/"
                continue
            i = j
            continue

        if lang == "rust" and c == "r":
            m = _RUST_RAW.match(src, i)
            if m:
                close = '"' + m.group(1)
                end = src.find(close, m.end())
                lit = src[m.end(): n if end < 0 else end]
                lit_end = n if end < 0 else end + len(close)
                yield i, lit, lit_end
                i = lit_end
                prev_significant = '"'
                continue

        if c == '"' or c == "`":
            end, lit, closed = _read_quoted(src, i, c)
            if closed:
                yield i, lit, end
            i = end
            prev_significant = c
            continue

        if c == "'":
            if lang == "rust":
                m = _RUST_CHAR.match(src, i)
                if not m:
                    i += 1          # a lifetime, not a literal
                    continue
                yield i, m.group(1), m.end()
                i = m.end()
                prev_significant = "'"
                continue
            end, lit, closed = _read_quoted(src, i, "'")
            if closed:
                yield i, lit, end
            i = end
            prev_significant = "'"
            continue

        if not c.isspace():
            prev_significant = c
        i += 1


def _matching_brace(src, start):
    """Index just past the '}' that closes the block opened at/after start."""
    i = start
    n = len(src)
    depth = 0
    seen = False
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if c == "/" and nxt == "/":
            j = src.find("\n", i)
            i = n if j < 0 else j
            continue
        if c == "/" and nxt == "*":
            j = src.find("*/", i + 2)
            i = n if j < 0 else j + 2
            continue
        if c == '"':
            i, _lit, _closed = _read_quoted(src, i, '"')
            continue
        if c == "'":
            m = _RUST_CHAR.match(src, i)
            if m:
                i = m.end()
                continue
            i += 1
            continue
        if c == "{":
            depth += 1
            seen = True
        elif c == "}":
            depth -= 1
            if seen and depth == 0:
                return i + 1
        i += 1
    return n


def blank_rust_test_modules(src):
    """Blank out the #[cfg(test)] modules, keeping every offset and newline.

    ★ A Rust test module lives INSIDE the production file, so "the
    production surface" is not a path -- it is the file minus its test
    modules.  The bytes are replaced by spaces (newlines are kept), so the
    offsets and the line numbers still point at the original text. ★
    """
    out = list(src)
    for m in _CFG_TEST.finditer(src):
        start = m.start()
        nl = src.find("\n", m.end())
        if nl < 0:
            continue
        end = _matching_brace(src, nl + 1)
        for k in range(start, min(end, len(out))):
            if out[k] != "\n":
                out[k] = " "
    return "".join(out)


def other_production_sources(root: Path):
    """Yield (repo-relative path, path, language) for the production TS / Rust.

    ★ "production" means "what a reader can reach".  For TypeScript that is
    decided by the file name (a *.test.ts is a test).  For Rust the test
    module lives inside the production file, so the file IS production and
    its #[cfg(test)] modules are blanked out by the scanner. ★
    """
    for rel_base in TS_ROOTS:
        base = root / rel_base
        if not base.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for name in filenames:
                if not name.endswith((".ts", ".tsx")):
                    continue
                if name.endswith(TS_TEST_SUFFIXES):
                    continue
                p = Path(dirpath) / name
                yield str(p.relative_to(root)).replace("\\", "/"), p, "ts"
    for rel_base in RUST_ROOTS:
        base = root / rel_base
        if not base.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for name in filenames:
                if not name.endswith(".rs"):
                    continue
                p = Path(dirpath) / name
                yield str(p.relative_to(root)).replace("\\", "/"), p, "rust"


# ------------------------------------------------------------------- checks
# ★ WHAT THE LAST RUN MEASURED ★ per face, the number of
# description literals the round-opening rule actually looked at.  Filled
# by check(); printed by main().  A face that is missing from this table
# was never reached -- which is exactly the failure the table exists to
# make visible.
LAST_FACE_COUNTS = {}


def check(root: Path):
    problems = []
    checked = 0
    LAST_FACE_COUNTS.clear()

    texts = {}
    for rel, path in main_java_files(root):
        text, err = read(path)
        if text is None:
            problems.append("NOT MEASURED: %s could not be read: %s" % (rel, err))
            continue
        texts[rel] = text

    for rel in (PLAN_EXECUTOR, DAG_PLAN, WORKFLOW_EVAL, INTENT_CLASSIFIER):
        if rel not in texts:
            problems.append("NOT MEASURED: %s does not exist -- the gate cannot check a "
                            "file it cannot find" % rel)

    # -- 1) no description string carries development history -----------
    literals_scanned = 0
    for rel, text in texts.items():
        stripped = strip_comments(text)
        for off, lit, _end in string_literals(stripped):
            literals_scanned += 1
            for marker in CHRONOLOGY_MARKERS:
                if marker in lit:
                    line = stripped.count("\n", 0, off) + 1
                    problems.append(
                        "%s:%d -- this description string carries development history "
                        "(%r) => the reader (the model, or a user reading --help) gets "
                        "archaeology where it needs the behaviour; the history belongs "
                        "in a comment"
                        % (rel, line, marker))
                    checked += 1
                    break

    # -- 1b) the same rule on the TypeScript / Rust faces -----------------
    #     ★ A RULE ABOUT WHAT A READER SEES HAS TO COVER EVERY FACE A
    #       READER CAN SEE ★ the desktop's Rust side writes log lines into
    #       the file the user opens when something breaks, so a Java-only
    #       sweep would leave half the product unmeasured.
    for rel, path, lang in other_production_sources(root):
        text, err = read(path)
        if text is None:
            problems.append("NOT MEASURED: %s could not be read: %s" % (rel, err))
            continue
        if lang == "rust":
            text = blank_rust_test_modules(text)
        for off, lit, _end in tsrs_literals(text, lang):
            literals_scanned += 1
            for marker in CHRONOLOGY_MARKERS:
                if marker in lit:
                    line = text.count("\n", 0, off) + 1
                    problems.append(
                        "%s:%d -- this %s string carries development history "
                        "(%r) => the reader (the model, or a user reading the log) "
                        "gets archaeology where it needs the behaviour; the history "
                        "belongs in a comment"
                        % (rel, line, lang, marker))
                    checked += 1
                    break

    # -- 1c) a description must not OPEN with an internal round id -------
    #     ★ THE MODEL- AND USER-VISIBLE FACES ONLY ★ a log
    #     line keeps its round breadcrumb (the developer reading the log
    #     CAN look the round up), and an internal engineering note keeps
    #     its citation (the repository declares `gapNote` to be internal).
    for rel, text in texts.items():
        face = face_of(rel)
        if face is None:
            continue
        stripped = strip_comments(text)
        lits = list(string_literals(stripped))
        spans = [(off, end) for off, _t, end in lits]
        LAST_FACE_COUNTS[face] = LAST_FACE_COUNTS.get(face, 0) + len(lits)
        for off, lit, _end in lits:
            if not ROUND_OPENING.search(lit):
                continue
            if is_log_literal(stripped, off, spans, "java"):
                continue
            line = stripped.count("\n", 0, off) + 1
            problems.append(
                "%s:%d -- this %s description OPENS with an internal round id "
                "(%r) => the reader (the model, or a user) cannot look that round "
                "up, and a leading round id reads as if it were part of the "
                "behaviour; the history belongs in a comment"
                % (rel, line, face, lit[:70]))
            checked += 1

    for rel, path, lang in other_production_sources(root):
        face = face_of(rel)
        if face is None:
            continue
        text, err = read(path)
        if text is None:
            problems.append("NOT MEASURED: %s could not be read: %s" % (rel, err))
            continue
        if lang == "rust":
            text = blank_rust_test_modules(text)
        lits = list(tsrs_literals(text, lang))
        spans = [(off, end) for off, _t, end in lits]
        lines = text.splitlines()
        LAST_FACE_COUNTS[face] = LAST_FACE_COUNTS.get(face, 0) + len(lits)
        for off, lit, _end in lits:
            if not ROUND_OPENING.search(lit):
                continue
            if is_log_literal(text, off, spans, lang):
                continue
            line_no = text.count("\n", 0, off)
            if lang == "ts" and is_internal_note(lines, line_no):
                continue
            problems.append(
                "%s:%d -- this %s description OPENS with an internal round id "
                "(%r) => the reader (the model, or a user) cannot look that round "
                "up, and a leading round id reads as if it were part of the "
                "behaviour; the history belongs in a comment"
                % (rel, line_no + 1, face, lit[:70]))
            checked += 1

    # -- 2) the known-false claims are gone, the truth is stated ---------
    for rel, claim, why in FORBIDDEN:
        if rel not in texts:
            continue
        checked += 1
        if claim in EXEMPTIONS:
            continue
        text = texts[rel]
        idx = text.find(claim)
        if idx >= 0:
            line = text.count("\n", 0, idx) + 1
            problems.append("%s:%d -- this description states something the code does not "
                            "do: %s" % (rel, line, why))
            checked += 1

    for rel, phrase, why in REQUIRED:
        if rel not in texts:
            continue
        checked += 1
        text = texts[rel]
        if phrase not in text:
            problems.append("%s -- the description does not contain %r: %s"
                            % (rel, phrase, why))

    # -- 2b) a claim the code has to back up ----------------------------
    for spec in CODE_BACKED_CLAIMS:
        rel = spec["file"]
        if rel not in texts:
            problems.append("NOT MEASURED: %s does not exist -- the gate cannot "
                            "check a file it cannot find" % rel)
            continue
        checked += 1
        text = texts[rel]
        claims = spec["claim"] in text
        code_does = CODE_BACKED_PREDICATES[spec["predicate"]](text)
        if claims and not code_does:
            problems.append("%s -- this description claims %r, but the code does "
                            "not do it: %s"
                            % (rel, spec["claim"], spec["why"]))
        if code_does and not claims:
            problems.append("%s -- the code now %s, but the description does not "
                            "say so any more: %s"
                            % (rel, spec["behaviour"], spec["why"]))

    # -- 3) a "no production caller" claim is checked against the code --
    for rel, cls, phrase in NO_CALLER_CLAIMS:
        if rel not in texts:
            continue
        checked += 1
        if phrase not in texts[rel]:
            problems.append("%s -- the description no longer contains %r, so this gate "
                            "can no longer check that claim (either the claim was "
                            "dropped on purpose, or the description was reworded -- "
                            "either way the table below has to follow)"
                            % (rel, phrase))
            continue
        callers = []
        for other, text in texts.items():
            if other == rel:
                continue
            # ★ A REFERENCE, NOT A MENTION ★ the comments are stripped
            # first: a javadoc that NAMES the class is not a caller, and
            # counting mentions would make this rule fire on prose.
            if cls in strip_comments(text):
                callers.append(other)
        if callers:
            problems.append("%s -- the description says there is NO production caller, "
                            "but production code calls it: %s => the description is now "
                            "false, and so is the register entry that repeats it"
                            % (rel, ", ".join(callers[:3])))

    # -- 3b) every "no production caller" claim is IN the table -------------
    #   ★ THE TABLE FOLLOWS THE TREE ★ a claim that nobody checks is a
    #   claim nobody keeps true -- and a table with no subject is a table
    #   nobody maintains.  => ⇒ the question is the OTHER one: a file that
    #   carries the phrase must be listed, or the claim is unchecked.
    checked += 1
    listed = set(rel for rel, _cls, _phrase in NO_CALLER_CLAIMS)
    for rel, text in texts.items():
        if "NO PRODUCTION CALLER" not in text:
            continue
        if rel in listed:
            continue
        problems.append(
            "%s -- this file claims NO PRODUCTION CALLER, but it is not in the "
            "table of claims, so the claim is not checked against the code -- "
            "the table has to follow the tree" % rel)

    # -- 4b) the exemptions must not be stale ---------------------------
    for claim in EXEMPTIONS:
        checked += 1
        if not any(claim in text for text in texts.values()):
            problems.append("the exemption for %r is STALE -- the string it excused is "
                            "gone, so the exemption is a hole nobody looks at any more"
                            % claim)

    # -- 4) a pointer must point at something the reader can find -------
    #     ★ THE SCOPE IS EVERY PRODUCTION SOURCE, NOT A TABLE ★ the
    #       first version of this rule scanned the "model face" -- a
    #       TABLE of directories.  ★ A table can be incomplete, and it
    #       was: the same false pointer also lived in
    #       `AetherCodeAgent` (aethercode-core) and in the SDK's copy
    #       of the identity block (aethercode-sdk), and NEITHER is on
    #       the model face.  ★ The rule therefore scans every
    #       production literal -- measured: 0 hits outside the prompt,
    #       so the wider scope costs nothing and closes the hole. ★
    #     ★ THE PARAGRAPH IS THE UNIT, AND THE PROXIMITY IS THE CLAIM ★
    #       a schema mention and a pointer into the prompt that sit NEXT
    #       TO EACH OTHER are one claim ("the schema is over there");
    #       a paragraph that mentions a schema somewhere else (and
    #       points at the prompt's own "Workflow section" for something
    #       else) is NOT the same thing, and flagging it would train
    #       people to ignore the gate. ★
    for rel, text in texts.items():
        stripped = strip_comments(text)
        for off, lit, _end in string_literals(stripped):
            for para in re.split(r"\n\s*\n", lit):
                flat = " ".join(para.split())
                if not flat:
                    continue
                hit = schema_pointer_hit(flat)
                if not hit:
                    continue
                checked += 1
                line = stripped.count("\n", 0, off) + 1
                problems.append(
                    "%s:%d -- this text points the reader at a place for a "
                    "schema (%r) => the prompt carries NO schema (the API "
                    "call does), so the pointer sends the model to a place "
                    "where there is nothing; say where the schema really "
                    "is instead" % (rel, line, flat[:160]))

    for rel, path, lang in other_production_sources(root):
        text, err = read(path)
        if text is None:
            problems.append("NOT MEASURED: %s could not be read: %s" % (rel, err))
            continue
        if lang == "rust":
            text = blank_rust_test_modules(text)
        for off, lit, _end in tsrs_literals(text, lang):
            for para in re.split(r"\n\s*\n", lit):
                flat = " ".join(para.split())
                if not flat:
                    continue
                hit = schema_pointer_hit(flat)
                if not hit:
                    continue
                checked += 1
                line = text.count("\n", 0, off)
                problems.append(
                    "%s:%d -- this %s text points the reader at a place for a "
                    "schema (%r) => the prompt carries NO schema (the API "
                    "call does), so the pointer sends the model to a place "
                    "where there is nothing; say where the schema really "
                    "is instead" % (rel, line + 1, lang, flat[:160]))

    # -- 4c) the premise of rule 4 is checked, not assumed --------------
    #     ★ the rule above says "the prompt carries no schema" -- so the
    #       gate measures that too.  If it ever stops being true, the
    #       rule has to be revisited on purpose, not by accident. ★
    for rel, text in texts.items():
        if PROMPT_FACE not in rel:
            continue
        checked += 1
        stripped = strip_comments(text)
        for off, lit, _end in string_literals(stripped):
            for marker in JSON_SCHEMA_MARKERS:
                if marker in lit:
                    line = stripped.count("\n", 0, off) + 1
                    problems.append(
                        "%s:%d -- the prompt carries a JSON schema (%r) => the "
                        "premise of the pointer rule is no longer true, so the "
                        "rule has to be revisited on purpose (R408 removed the "
                        "schema copy because the API call already carries it)"
                        % (rel, line, marker))

    return checked, problems, literals_scanned


# ------------------------------------------------------------------- self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts.

    ★ THE HOUSE RULE: measure a language's shape with that language's own
    parser, or give your own scanner a self-check.  This gate hand-writes a
    scanner for TypeScript and Rust, so the scanner has to be able to prove
    it is still a scanner. ★

    ★ The failure this guards against is the one that bit us before: a
    naive quote pairing gets dragged out of shape by an apostrophe in a
    comment, and then the gate reports a DIFFERENT number than the truth --
    and a gate that reports the wrong direction is read as a product
    defect. ★
    """
    problems = []

    def lits(src, lang="ts"):
        return [t for _, t, _e in tsrs_literals(src, lang)]

    # -- the Java scanner --
    if [t for _, t, _e in string_literals('"a" + "b"')] != ["a", "b"]:
        problems.append("the Java literal scanner miscounts two literals")
    if [t for _, t, _e in string_literals('"a\\"b"')] != ['a"b']:
        problems.append("the Java literal scanner mishandles an escaped quote")
    # the end offset is what lets a caller walk back over a statement
    spans = [(o, e) for o, _t, e in string_literals('"a" + "b"')]
    if spans != [(0, 3), (6, 9)]:
        problems.append("the Java literal scanner reports the wrong end offsets")
    # ★ A TEXT BLOCK IS ONE LITERAL ★ the system prompt is written in
    #   text blocks; a scanner that pairs quotes two by two chops them
    #   into fragments, and a rule about whole sentences then cannot
    #   see the model face at all.
    block = 'String s = """\n  the "Tools" section below for the schema\n  """;'
    got = [t for _, t, _e in string_literals(block)]
    if len(got) != 1 or "the \"Tools\" section below for the schema" not in got[0]:
        problems.append("the Java literal scanner does not read a text block as one "
                        "literal (got %d literal(s))" % len(got))
    # a comment marker inside a text block is CONTENT, not a comment
    stripped_block = strip_comments('String s = """\n  see http://x // not a comment\n  """;')
    if "not a comment" not in stripped_block:
        problems.append("the Java comment stripper eats the content of a text block")
    # ★ AND A COMMENT BEFORE A TEXT BLOCK MUST NOT EAT IT ★
    if "keep me" not in strip_comments('// drop me\nString s = """keep me""";'):
        problems.append("the Java comment stripper is dragged out of shape by a "
                        "text block that follows a comment")

    # -- the pointer rule --
    # ★ BOTH WORD ORDERS ★ the rule must catch "the pointer introduces
    #   the schema" AND "the schema is in the pointed place" -- the first
    #   version of this rule only knew the first one, and the reverse
    #   check caught it.
    if not schema_pointer_hit(
            'see the "Tools" section below for the per-tool JSON schema'):
        problems.append("the pointer rule misses a pointer that promises a schema")
    if not schema_pointer_hit(
            'Re-read the tool schema in the "Tools" section of this prompt.'):
        problems.append("the pointer rule misses a schema named next to the pointer")
    if not schema_pointer_hit(
            'the per-tool JSON schema is in the Tools section'):
        problems.append("the pointer rule misses a schema said to live at a section")
    if schema_pointer_hit(
            'the schema for each tool arrives with the tool itself, in the API '
            "call's tool list"):
        problems.append("the pointer rule fires on a sentence that says where the "
                        "schema really is")
    if schema_pointer_hit(
            'the active mode is in the Environment section ("Permission mode: '
            'ACCEPT_TASK")'):
        problems.append("the pointer rule fires on a pointer that promises no schema")
    if schema_pointer_hit(
            'spans more than one logical concern (e.g. schema + transport + UI)'):
        problems.append("the pointer rule fires on a paragraph that mentions a schema "
                        "and points nowhere")
    if schema_pointer_hit('the tool schema arrives with the tool'):
        problems.append("the pointer rule fires on a schema mention with no pointer "
                        "anywhere near it")

    # -- the TypeScript scanner --
    if lits('const a = "x";') != ["x"]:
        problems.append("the TS scanner misses a double-quoted literal")
    if lits("const a = 'x';") != ["x"]:
        problems.append("the TS scanner misses a single-quoted literal")
    if lits("const a = `x${y}z`;") != ["x${y}z"]:
        problems.append("the TS scanner mishandles a template literal")
    if lits("const a = 'it\\'s';") != ["it's"]:
        problems.append("the TS scanner mishandles an escaped quote")
    # ★ AN APOSTROPHE IN A COMMENT MUST NOT OPEN A STRING ★
    if lits("// it's fine\nconst a = \"x\";") != ["x"]:
        problems.append("the TS scanner is dragged out of shape by a quote in a comment")
    if lits("/* it's fine */\nconst a = \"x\";") != ["x"]:
        problems.append("the TS scanner is dragged out of shape by a quote in a block comment")
    # ★ A QUOTE INSIDE A REGEX LITERAL MUST NOT OPEN A STRING ★
    if lits("const a = /[']/;\nconst b = \"x\";") != ["x"]:
        problems.append("the TS scanner is dragged out of shape by a quote in a regex literal")
    if lits("const a = \"http://x\";") != ["http://x"]:
        problems.append("the TS scanner cuts a literal at a comment marker")

    # -- the Rust scanner --
    if lits("fn f(x: &'a str) { let y = \"z\"; }", "rust") != ["z"]:
        problems.append("the Rust scanner mistakes a lifetime for a char literal")
    if lits("let c = 'x';", "rust") != ["x"]:
        problems.append("the Rust scanner misses a char literal")
    if lits('let s = r#"a"b"#;', "rust") != ['a"b']:
        problems.append("the Rust scanner mishandles a raw string")
    if lits('let s = "a//b";', "rust") != ["a//b"]:
        problems.append("the Rust scanner cuts a literal at a comment marker")
    if lits("let s = \"a/*b\";", "rust") != ["a/*b"]:
        problems.append("the Rust scanner cuts a literal at a block-comment marker")

    # -- the round-opening rule --
    if not ROUND_OPENING.search("R362: name of an agent"):
        problems.append("the round-opening scanner misses a round id at the front")
    if not ROUND_OPENING.search("  R80a: threshold"):
        problems.append("the round-opening scanner misses a leading indent")
    if ROUND_OPENING.search("the daemon has NO update RPC at all"):
        problems.append("the round-opening scanner fires on ordinary prose")

    # -- the log-line test --
    src = 'LOG.warn("x");'
    lit_list = list(string_literals(src))
    spans = [(o, e) for o, _t, e in lit_list]
    if not is_log_literal(src, lit_list[0][0], spans, "java"):
        problems.append("the log-literal test does not see a logger call")
    src = 'int x = "y";'
    lit_list = list(string_literals(src))
    spans = [(o, e) for o, _t, e in lit_list]
    if is_log_literal(src, lit_list[0][0], spans, "java"):
        problems.append("the log-literal test calls a plain literal a log line")
    # a ';' inside a string must not end the statement early
    src = 'LOG.warn("a;b"); int x = "c";'
    lit_list = list(string_literals(src))
    spans = [(o, e) for o, _t, e in lit_list]
    if not is_log_literal(src, lit_list[0][0], spans, "java"):
        problems.append("the log-literal test is defeated by a ';' inside a string")

    # -- the internal-note test --
    if not is_internal_note(['  gapNote:', '    "R374: x",'], 1):
        problems.append("the internal-note test does not recognise a gapNote")
    if is_internal_note(['  title:', '    "Update",'], 1):
        problems.append("the internal-note test exempts a user-facing title")

    # -- the Rust test-module blanking --
    sample = "#[cfg(test)]\nmod t {\n  let s = \"x\";\n}\nlet p = \"y\";\n"
    blanked = blank_rust_test_modules(sample)
    if lits(blanked, "rust") != ["y"]:
        problems.append("the Rust test-module blanking does not remove the test module")
    if blanked.count("\n") != sample.count("\n"):
        problems.append("the Rust test-module blanking does not preserve the line count")
    if blanked.find("y") != sample.find("y"):
        problems.append("the Rust test-module blanking moves the text it keeps")

    return problems


# ------------------------------------------------------------------ reverse
# ★ each mutation must turn the gate RED, and be caught by the rule it
#   claims to test (matched by the marker, not "anything red will do") ★
REVERSE_MUTATIONS = [
    # ★ R507: NEEDLE 4 USED TO BE DEAD ★ it injected a CALL, and the rule it
    # claimed to test was the "no production caller" table -- which R491
    # emptied (the accessor got a production reader, so the claim is gone).
    # Since the table was empty, nothing could fire, so the needle survived
    # every run.  ==> ★ **A reverse check that nobody runs stays red and
    # nobody notices**; and a rule that is REWRITTEN leaves its needle
    # pointing at the old rule.  The needle is now anchored on the rule that
    # exists today: a file that carries the phrase must BE in the table.

    ("1. a description string carries development history",
     "aethercode/aethercode-tools/src/main/java/org/aethercode/tools/shell/BashTool.java",
     '"If true, stream each output line as a progress message "',
     '"Prior round: if true, stream each output line as a progress message "',
     "carries development history"),
    ("2. a known-false description comes back",
     DAG_PLAN,
     "IS GONE",
     "IS GONE — it compares against {@code StructuredPlan}",
     "states something the code does not do"),
    ("3. the description stops stating the truth",
     DAG_PLAN,
     "IS GONE",
     "SOMETHING ELSE ENTIRELY",
     "does not contain"),
    ("4. a 'no production caller' claim is not in the table of claims",
     "aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java",
     "public class AetherCodeEngine implements Subagent.SubagentEngine {",
     "public class AetherCodeEngine implements Subagent.SubagentEngine { "
     "/* NO PRODUCTION CALLER */",
     "the table has to follow the tree"),
    ("5. a TypeScript string carries development history",
     "aethercode-desktop/src/App.tsx",
     'path="/trash"',
     'path="/trash prior round"',
     "carries development history"),
    ("6. a Rust string carries development history",
     "aethercode-desktop/src-tauri/src/lib.rs",
     '"NEEDS_CWD"',
     '"NEEDS_CWD prior round"',
     "carries development history"),
    ("8. a description opens with a round id",
     "aethercode/aethercode-tools/src/main/java/org/aethercode/tools/task/AgentTool.java",
     '"Name of an agent from AgentRegistry',
     '"R362: name of an agent from AgentRegistry',
     "OPENS with an internal round id"),
    ("7. a Chinese development-history marker comes back",
     "aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/RetryHelper.java",
     '"attempt {} of {} failed: {}"',
     '"attempt {} of {} failed: {} 对应历史 round"',
     "carries development history"),
    ("9. the no-prompter default is described the other way round again",
     PERMISSION_PROMPTER,
     "the policy's ask path has\n * nobody to ask",
     "the policy's ask path has\n * nobody to ask, so it surfaces a deny to the orchestrator for everything else",
     "states something the code does not do"),
    ("10. the prompt points the model at a schema it does not carry",
     "aethercode/aethercode-prompts/src/main/java/org/aethercode/prompts/SystemPrompt.java",
     "parameter from the tool's input schema (the schema for each tool\n"
     "                  arrives with the tool itself, in the API call's tool list). An\n"
     "                  `input: {}` is rejected",
     "parameter from the tool's input schema (see the \"Tools\" section\n"
     "                  below for the per-tool JSON schema). An `input: {}` is rejected",
     "points the reader at a place for a schema"),
    ("11. the agent fragment points the model at a schema it does not carry",
     "aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/AetherCodeAgent.java",
     "**Re-read the tool schema** that came with the tool\n"
     "                   itself: every tool's `required` fields and their types\n"
     "                   arrive with the tool in the API call's tool list.",
     "**Re-read the tool schema** in the \"Tools\" section of\n"
     "                   this prompt. Each tool lists its `required` fields and\n"
     "                   their types.",
     "points the reader at a place for a schema"),
    ("12. the description claims a cancellation the code does not do",
     HOOK_REGISTRY,
     "the registry stops waiting for",
     "the registry stops waiting for it (its future is cancelled so its "
     "result is discarded)",
     "description claims"),
    ("13. the code cancels the hook's future and the description does not say so",
     HOOK_REGISTRY,
     "                } catch (TimeoutException te) {\n"
     "                    o = onHookFailure(h, kind, \"timed out after \" + timeoutMs + \"ms\");",
     "                } catch (TimeoutException te) {\n"
     "                    CompletableFuture<Hook.Outcome> abandoned = new CompletableFuture<>();\n"
     "                    abandoned.cancel(false);\n"
     "                    o = onHookFailure(h, kind, \"timed out after \" + timeoutMs + \"ms\");",
     "the code now"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="description-truth-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel, path in main_java_files(root):
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(path, dst)
        # ★ the TypeScript and Rust faces are copied too ★ a mutation there
        #   is only measured if the face is present in the tree the gate
        #   reads.
        for rel, path, _lang in other_production_sources(root):
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(path, dst)

        for label, rel, old, new, expect in REVERSE_MUTATIONS:
            path = base / rel
            if not path.exists():
                print("  X SETUP BROKEN: %s does not exist" % rel)
                missed.append(label)
                continue
            original = path.read_bytes()
            try:
                text = original.decode("utf-8")
                if old not in text:
                    print("  X SETUP BROKEN: %s -- the mutation anchor is not in %s"
                          % (label, rel))
                    missed.append(label)
                    continue
                path.write_bytes(text.replace(old, new, 1).encode("utf-8"))
                _checked, problems, _lits = check(base)
                if not problems:
                    print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                    missed.append(label)
                elif not any(expect in p for p in problems):
                    print("  X %-52s -> caught, but for the WRONG reason (%s) -- "
                          "the mutation was not measured" % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-52s -> %d problem(s): %s"
                          % (label, len(problems), problems[0][:100]))
            finally:
                path.write_bytes(original)
    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))" % len(REVERSE_MUTATIONS))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate the descriptions and assert each rule is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _ROOT

    print("root: %s" % root)
    print()

    # ★ THE INSTRUMENT IS CHECKED FIRST ★ a broken instrument reports a
    #   direction of its own choosing, and a reader cannot tell that apart
    #   from a product defect -- "not measured" has to look different from
    #   "green".
    instrument = self_check()
    if instrument:
        for p in instrument:
            print("  X the measuring instrument is broken: %s" % p)
        print()
        print("BROKEN: the gate cannot measure, so it cannot pass")
        return 1
    print("=== the instrument agrees with hand-computed literals ===")
    print()

    if args.reverse:
        return run_reverse(root)

    checked, problems, literals = check(root)
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s), over %d description literal(s) in the "
          "production sources (java + typescript + rust)" % (checked, literals))
    print("the round-opening rule looked at %d literal(s) on the model face "
          "and %d on the user face"
          % (LAST_FACE_COUNTS.get("model", 0), LAST_FACE_COUNTS.get("user", 0)))
    for face in sorted(LAST_FACE_COUNTS):
        if LAST_FACE_COUNTS[face] == 0:
            print("  X the %s face was reached but held no literal -- the rule "
                  "measured nothing there" % face)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every description this repository ships is true.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
