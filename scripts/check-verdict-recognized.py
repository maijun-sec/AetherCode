#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE VERDICT-LEVEL ANSWER, AND A NAME THAT SAYS WHAT IT MEASURES (R491)

THE TWO DEFECTS THIS GATE WAS WRITTEN FOR
=========================================

1. THE ACCESSOR'S NAME CLAIMED MORE THAN IT MEASURED.  The verdict has TWO
   axes: the DOMAIN axis (what KIND of work this is) and the CAPABILITY
   axis (whether the answer has to land on disk).  The accessor
   ``Intent.isConfident()`` measured ONE of them -- the domain axis -- and
   its name read as "the verdict is confident", i.e. the whole verdict.
   It also had no production reader at all, so the name was the only thing
   a reader had.

2. THE VERDICT-LEVEL QUESTION HAD NO ANSWER ANYWHERE.  "did EITHER axis
   recognise something?" cannot be derived from the LABEL: the label is the
   DOMAIN axis's kind, and a turn the CAPABILITY axis recognised while the
   domain axis did not still publishes "not recognised" -- while it holds
   the write channel.  A client reading only the label would report "nothing
   was recognised" about a turn that is writing files.

=> The accessor was renamed to say what it measures (``hasDomainSignal``),
   a verdict-level accessor was added (``isRecognized``), and the daemon
   publishes it on BOTH carriers under ONE key.

=> AND THE REASON MOVED (register row 145): the header's chip carried the
   reason as its TAIL, and a narrow terminal drops a chip's tail first --
   so the reason, the one part the user needs when the verdict looks
   wrong, was the FIRST thing to disappear.  It now travels with the turn
   it explains, in the scrolling area.

WHAT THIS GATE MEASURES
=======================

The SHAPE, not the meaning:

  1. the old accessor is GONE -- a rename that leaves the old name behind is
     two answers to one question;
  2. the two new accessors are declared;
  3. the verdict accessor is BUILT ON the domain accessor -- two accessors
     that answer the same question must not compute it twice;
  4. the verdict accessor is not the domain accessor under a new name -- it
     must ask the SECOND axis too;
  5. the bit travels on BOTH carriers, under ONE key;
  6. the published value is the daemon's OWN answer -- not the domain
     accessor's answer wearing the verdict accessor's name;
  7. the engine ASKS the classifier instead of answering for it;
  8. the header's chip carries the "what" only -- the reason is no longer
     its tail;
  9. the reason travels WITH THE TURN (the scrolling area), not with the
     caption row;
 10. the TUI's reader is THREE-STATE (absent / yes / no);
 11. the desktop reads the bit in three states, from BOTH carriers, and
     shows it.

★ WHY THE COMMENTS ARE STRIPPED ★ a javadoc has to be able to NAME the old
thing -- that is how a reader learns what happened.  So the code is
measured, not the prose.

★ WHY THE MEASUREMENT IS NOT ABOUT WORDING ★ the reason and the turn line
are prose the user reads.  A gate that pinned their spelling would pin a
copy.  The gate pins the SHAPE (who carries the reason, who reads the
bit), and the Java/TS tests pin the meaning.

THREE STATES, NOT TWO (house rule)
===================================

  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-verdict-recognized.py [--root <repo>]
    python -B scripts/check-verdict-recognized.py --reverse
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
import re
import shutil
import sys
import tempfile
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

INTENT_REL = ("aethercode/aethercode-core/src/main/java/org/aethercode/core/"
              "intent/IntentClassifier.java")
ENGINE_REL = ("aethercode/aethercode-core/src/main/java/org/aethercode/core/"
              "engine/QueryEngine.java")
EVENT_REL = ("aethercode/aethercode-core/src/main/java/org/aethercode/core/"
             "stream/StreamEvent.java")
METHODS_REL = ("aethercode/aethercode-protocol/src/main/java/org/"
               "aethercode/protocol/methods/AetherCodeMethods.java")
VERDICT_ROWS_REL = "aethercode-tui/src/verdictRows.ts"
TUI_HEADER_REL = "aethercode-tui/src/components/Header.tsx"
TUI_REL = "aethercode-tui/src/tui.tsx"
DESK_STORE_REL = "aethercode-desktop/src/store/index.ts"
DESK_HEADER_REL = "aethercode-desktop/src/components/Header.tsx"

ALL_RELS = (INTENT_REL, ENGINE_REL, EVENT_REL, METHODS_REL, VERDICT_ROWS_REL,
            TUI_HEADER_REL, TUI_REL, DESK_STORE_REL, DESK_HEADER_REL)

# the old name, and the two new ones
OLD_ACCESSOR = "isConfident"
DOMAIN_ACCESSOR = "public boolean hasDomainSignal() {"
VERDICT_ACCESSOR = "public boolean isRecognized() {"

# the wire key
BIT_KEY = "intentRecognized"

# the frame's component
FRAME_COMPONENT = "Boolean intentRecognized"

# the desktop's three-state read: the bit, a COMPARISON and the type test on
# ONE line.
# ★ THE COMPARISON IS PART OF THE NEEDLE ★ without it the pattern also
#   matches the TYPE DECLARATION (`intentRecognized: boolean | null;`), and
#   a count that includes a declaration counts a carrier that does not
#   exist.  ★ The self-check below plants exactly that declaration and
#   proves it is NOT counted.
DESK_READ_RE = re.compile(r"intentRecognized[^\n]*(===|==)[^\n]*boolean")

# ★ A TYPE TEST, NOT A TYPE ★ the reader's signature already says
#   ``boolean | null`` -- so a needle that merely looks for the word
#   ``boolean`` is satisfied by the RETURN TYPE.  The needle has to be the
#   test itself: a `typeof` comparison against the word.
TYPE_TEST_RE = re.compile(r"typeof\s+\w+\s*===?\s*[\"']boolean[\"']")


# ------------------------------------------------------------ the readers
def strip_java_comments(src):
    """The CODE, without the comments.  String and char literals survive."""
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j + 3
            out.append(src[i:j])
            i = j
            continue
        if c == '"' or c == "'":
            q = c
            out.append(c)
            i += 1
            while i < n:
                if src[i] == "\\":
                    out.append(src[i])
                    i += 1
                    if i < n:
                        out.append(src[i])
                        i += 1
                    continue
                out.append(src[i])
                if src[i] == q:
                    i += 1
                    break
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            while i < n and src[i] != "\n":
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "*":
            i += 2
            while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                i += 1
            i += 2
            continue
        out.append(c)
        i += 1
    return "".join(out)


def strip_ts_comments(src):
    """The CODE, without the comments.  String and template literals survive."""
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            while i < n and src[i] != "\n":
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "*":
            i += 2
            while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                i += 1
            i += 2
            continue
        if c in ('"', "'", "`"):
            q = c
            out.append(c)
            i += 1
            while i < n:
                if src[i] == "\\":
                    out.append(src[i])
                    i += 1
                    if i < n:
                        out.append(src[i])
                        i += 1
                    continue
                out.append(src[i])
                if src[i] == q:
                    i += 1
                    break
                i += 1
            continue
        out.append(c)
        i += 1
    return "".join(out)


def mask_literals(code):
    """The same text with every string/char literal's CONTENT blanked out.

    ★ WHY THIS EXISTS ★ a brace counter that also counts the braces inside
    a string literal ends the method early -- and a method cut in half
    measures half of the thing, which usually passes.  The masked text has
    the SAME LENGTH as the original, so the indices still line up and the
    body can be sliced out of the ORIGINAL text.
    """
    out = list(code)
    n = len(code)
    i = 0
    while i < n:
        c = code[i]
        if code.startswith('"""', i):
            j = code.find('"""', i + 3)
            j = n if j < 0 else j
            for k in range(i, min(n, j + 3)):
                if out[k] != "\n":
                    out[k] = " "
            i = j + 3
            continue
        if c == '"' or c == "'":
            q = c
            j = i + 1
            while j < n:
                if code[j] == "\\":
                    j += 2
                    continue
                if code[j] == q:
                    break
                j += 1
            j = min(j, n - 1)
            for k in range(i, j + 1):
                if out[k] != "\n":
                    out[k] = " "
            i = j + 1
            continue
        i += 1
    return "".join(out)


def method_body(code, header):
    """The body of the method that starts with `header`, or None."""
    i = code.find(header)
    if i < 0:
        return None
    masked = mask_literals(code)
    depth = 0
    started = False
    for j in range(i + len(header) - 1, len(code)):
        c = masked[j]
        if c == "{":
            depth += 1
            started = True
        elif c == "}":
            depth -= 1
            if started and depth == 0:
                return code[i:j + 1]
    return None


def statements_of(code, header):
    """The STATEMENTS of a method -- everything after its opening brace.

    ★ WHY THIS EXISTS ★ a method's SIGNATURE carries a return type, and a
    return type is not a type test.  ``boolean | null`` in the signature
    would satisfy a needle that looks for ``boolean`` -- so the needle
    would be satisfied by the declaration instead of by the code that
    reads the wire.  Measuring the statements removes the declaration from
    the measurement.
    """
    body = method_body(code, header)
    if body is None:
        return None
    j = body.find("{")
    if j < 0:
        return None
    return body[j + 1:]


def branch_body(code, marker):
    """The block of an ``if (...) { ... } else if (...) { ... }`` chain."""
    i = code.find(marker)
    if i < 0:
        return ""
    j = code.find("{", i)
    if j < 0:
        return ""
    masked = mask_literals(code)
    depth = 0
    for k in range(j, len(code)):
        c = masked[k]
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0:
                return code[j:k + 1]
    return ""


def case_block(code, marker):
    """The statements of a ``case`` arm -- up to the next arm."""
    i = code.find(marker)
    if i < 0:
        return ""
    j = code.find("\n    case ", i)
    k = code.find("\n    default", i)
    ends = [x for x in (j, k) if x >= 0]
    if not ends:
        return code[i:]
    return code[i:min(ends)]


def published_keys(body):
    """The wire keys a Java body publishes."""
    return set(re.findall(r'\.put\(\s*"([^"]+)"', body))


def put_value(body, key):
    """The VALUE expression of the ``.put("key", ...)`` statement, or ''."""
    m = re.search(r'\.put\(\s*"%s"\s*,(.*?)\);' % re.escape(key), body, re.S)
    return m.group(1) if m else ""


def read_source(root, rel):
    """The CODE of a source file, or None when it cannot be read."""
    p = root / rel
    if not p.is_file():
        return None
    try:
        raw = p.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return None
    if rel.endswith(".java"):
        return strip_java_comments(raw)
    return strip_ts_comments(raw)


# ---------------------------------------------------------------- the checks
def run_checks(root):
    problems = []
    checked = 0

    src = {}
    for rel in ALL_RELS:
        code = read_source(root, rel)
        if code is None:
            return 0, ["NOT MEASURED: cannot read %s" % rel]
        src[rel] = code

    intent = src[INTENT_REL]
    engine = src[ENGINE_REL]
    event = src[EVENT_REL]
    methods = src[METHODS_REL]
    verdict_rows = src[VERDICT_ROWS_REL]
    tui_header = src[TUI_HEADER_REL]
    tui = src[TUI_REL]
    desk_store = src[DESK_STORE_REL]
    desk_header = src[DESK_HEADER_REL]

    # ---- 1. the old accessor is gone ------------------------------------
    checked += 1
    if OLD_ACCESSOR in intent:
        problems.append(
            "the-old-accessor-is-gone: %s still declares %s -- the name that "
            "claims more than the accessor measures is still on offer, and "
            "two names for one question are two answers"
            % (INTENT_REL, OLD_ACCESSOR))

    # ---- 2. the two new accessors are declared ---------------------------
    checked += 1
    if DOMAIN_ACCESSOR not in intent:
        problems.append(
            "the-two-accessors-exist: %s does not declare %s -- the accessor "
            "that measures the DOMAIN axis must exist and must say so"
            % (INTENT_REL, DOMAIN_ACCESSOR))
    if VERDICT_ACCESSOR not in intent:
        problems.append(
            "the-two-accessors-exist: %s does not declare %s -- the "
            "VERDICT-level question has no answer" % (INTENT_REL, VERDICT_ACCESSOR))

    # ---- 3. the verdict accessor is BUILT ON the domain accessor --------
    checked += 1
    verdict_body = method_body(intent, VERDICT_ACCESSOR)
    if verdict_body is None:
        problems.append(
            "the-verdict-accessor-is-built-on-the-domain-accessor: NOT "
            "MEASURED: %s does not contain %r" % (INTENT_REL, VERDICT_ACCESSOR))
    elif "hasDomainSignal" not in verdict_body:
        problems.append(
            "the-verdict-accessor-is-built-on-the-domain-accessor: %s does not "
            "ask the DOMAIN accessor -- two accessors that answer the same "
            "question must not compute it twice" % INTENT_REL)

    # ---- 4. the verdict accessor asks the SECOND axis too ----------------
    checked += 1
    if verdict_body is not None and "requestsWorkspaceChange" not in verdict_body:
        problems.append(
            "the-verdict-accessor-is-not-the-domain-accessor-renamed: %s does "
            "not ask the CAPABILITY axis -- the verdict-level answer is "
            "'did EITHER axis recognise something', and the domain accessor "
            "alone cannot say that" % INTENT_REL)

    # ---- 5. the bit travels on BOTH carriers, under ONE key --------------
    checked += 1
    state_body = method_body(methods, "public Object getState(")
    frame_body = branch_body(methods, "ev instanceof StreamEvent.RunStart rs")
    if not state_body:
        problems.append(
            "the-bit-travels-on-both-carriers: NOT MEASURED: "
            "AetherCodeMethods.getState could not be located")
    elif BIT_KEY not in published_keys(state_body):
        problems.append(
            "the-bit-travels-on-both-carriers: getState does not publish %s -- "
            "a client that polls the state would never learn the answer"
            % BIT_KEY)
    if not frame_body:
        problems.append(
            "the-bit-travels-on-both-carriers: NOT MEASURED: the run_start "
            "branch of eventToMap could not be located")
    elif BIT_KEY not in published_keys(frame_body):
        problems.append(
            "the-bit-travels-on-both-carriers: the run_start frame does not "
            "publish %s -- the two answers no longer have the same shape, so "
            "a client needs a reader per answer and the two drift" % BIT_KEY)

    # ---- 6. the published value is the daemon's OWN answer ----------------
    checked += 1
    if state_body:
        value = put_value(state_body, BIT_KEY)
        if value and "isRecognized" not in value:
            problems.append(
                "the-published-value-is-the-daemon-s-own-answer: getState "
                "publishes %s without asking the VERDICT-level accessor -- "
                "the domain accessor's answer is a DIFFERENT answer, and "
                "shipping it under the verdict's name is a lie" % BIT_KEY)
    if frame_body:
        value = put_value(frame_body, BIT_KEY)
        if value and "intentRecognized()" not in value:
            problems.append(
                "the-published-value-is-the-daemon-s-own-answer: the "
                "run_start frame does not publish the frame's own %s"
                % BIT_KEY)

    # ---- 7. the engine ASKS the classifier ------------------------------
    checked += 1
    if FRAME_COMPONENT not in event:
        problems.append(
            "the-engine-asks-the-classifier: %s does not carry %s -- the "
            "frame has nowhere to put the answer" % (EVENT_REL, FRAME_COMPONENT))
    if "isRecognized()" not in engine:
        problems.append(
            "the-engine-asks-the-classifier: %s never asks the classifier "
            "for the verdict-level answer -- it must not answer for the "
            "classifier" % ENGINE_REL)
    elif "hasDomainSignal()" in engine:
        problems.append(
            "the-engine-asks-the-classifier: %s asks the DOMAIN accessor -- "
            "the engine publishes the DOMAIN axis's answer under the "
            "verdict's name" % ENGINE_REL)

    # ---- 8. the header's chip carries the "what" only --------------------
    checked += 1
    if "verdictChipText(state.verdict, false)" not in tui_header:
        problems.append(
            "the-header-chip-carries-the-what-only: %s does not render the "
            "chip WITHOUT the reason -- a narrow terminal drops the chip's "
            "tail, and the tail used to be the reason" % TUI_HEADER_REL)
    if "verdictChipText(state.verdict, true)" in tui_header:
        problems.append(
            "the-header-chip-carries-the-what-only: %s renders the chip WITH "
            "the reason -- the caption row is what a narrow terminal trims, "
            "so the reason goes back to being the first thing to disappear"
            % TUI_HEADER_REL)

    # ---- 9. the reason travels WITH THE TURN ----------------------------
    checked += 1
    run_start = case_block(tui, 'case "run_start":')
    if not run_start:
        problems.append(
            "the-reason-travels-with-the-turn: NOT MEASURED: the TUI's "
            "run_start branch could not be located")
    else:
        if "verdictTurnLine" not in run_start:
            problems.append(
                "the-reason-travels-with-the-turn: the TUI's run_start branch "
                "never asks for the turn's line -- the reason is only on the "
                "caption row, and the caption row is what a narrow terminal "
                "trims")
        if "sideNote" not in run_start:
            problems.append(
                "the-reason-travels-with-the-turn: the turn's line is not "
                "appended to the transcript -- a line that is not in the "
                "scrolling area is still a line on the caption row")

    # ---- 9b. the verdict arrives without a turn TOO --------------------
    checked += 1
    # ★ TWO DOORS ★ the reason lives with the turn it explains -- but a
    #   verdict can arrive WITHOUT a turn (a reload, a reconnect, a
    #   session switch).  With ONE door, the reason is gone exactly when
    #   the user reconnects and asks "why did it do that?" -- which is the
    #   moment the verdict is read at boot FOR.  ⇒ ⇒ the line is asked for
    #   from both: the frame path and the boot path.
    n_turn_line = tui.count("verdictTurnLine(")
    if n_turn_line < 2:
        problems.append(
            "the-verdict-arrives-without-a-turn-too: %s asks for the turn's "
            "line %d time(s) -- the frame path and the BOOT path both need "
            "it, or a reload keeps the verdict and loses the reason"
            % (TUI_REL, n_turn_line))

    # ---- 10. the TUI's reader is THREE-STATE ----------------------------
    checked += 1
    # ★ THE STATEMENTS, NOT THE SIGNATURE ★ the reader's own signature
    #   says ``boolean | null`` -- that is the RETURN TYPE, not a type test,
    #   and a needle that matched it would be satisfied by the declaration.
    bool_statements = statements_of(verdict_rows, "function bool(")
    if not bool_statements:
        problems.append(
            "the-tui-reader-is-three-state: NOT MEASURED: %s does not "
            "contain a boolean reader" % VERDICT_ROWS_REL)
    else:
        if not TYPE_TEST_RE.search(bool_statements):
            problems.append(
                "the-tui-reader-is-three-state: the reader does not test the "
                "TYPE of the value -- an absent bit would be read as a 'no'")
        if "null" not in bool_statements:
            problems.append(
                "the-tui-reader-is-three-state: the reader has no 'absent' "
                "answer -- 'the daemon did not say' and 'the daemon said no' "
                "are different answers")
    if BIT_KEY not in verdict_rows:
        problems.append(
            "the-tui-reader-is-three-state: %s never mentions %s -- the "
            "daemon publishes it and nobody reads it" % (VERDICT_ROWS_REL, BIT_KEY))

    # ---- 11. the desktop reads the bit in three states, from both -------
    checked += 1
    n_reads = len(DESK_READ_RE.findall(desk_store))
    if n_reads < 2:
        problems.append(
            "the-desktop-reads-the-bit-in-three-states: %s reads %s %d "
            "time(s) with a type test -- it must read it from BOTH carriers "
            "(the run_start frame and the polled getState), and a read "
            "without a type test turns an absent bit into a 'no'"
            % (DESK_STORE_REL, BIT_KEY, n_reads))
    if BIT_KEY not in desk_header:
        problems.append(
            "the-desktop-reads-the-bit-in-three-states: %s never mentions %s "
            "-- the desktop reads the verdict but not the answer"
            % (DESK_HEADER_REL, BIT_KEY))

    return checked, problems


# -------------------------------------------------------------- the self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts."""
    problems = []

    # ★ THE COMMENT STRIPPER MUST SEE THE CODE ★
    src = ('class A { /** public boolean isRecognized() { } */ int x = 1; '
           'String s = "a // b"; }')
    stripped = strip_java_comments(src)
    if "public boolean isRecognized()" in stripped:
        problems.append("the comment stripper does not remove a block comment")
    if "int x = 1" not in stripped:
        problems.append("the comment stripper eats the code")
    if '"a // b"' not in stripped:
        problems.append("the comment stripper eats a string literal")

    # ★ THE BRACE COUNTER MUST NOT STOP INSIDE A LITERAL ★
    sample = ('class C {\n'
              '  public boolean isRecognized() {\n'
              '    if (x) { y(); }\n'
              '    log("a } brace in a string");\n'
              '  }\n'
              '  public boolean other() { z(); }\n'
              '}\n')
    body = method_body(strip_java_comments(sample), VERDICT_ACCESSOR)
    if body is None:
        problems.append("the body extractor cannot find the verdict accessor")
    else:
        if "z()" in body:
            problems.append("the body extractor runs past the end of the method")
        if "y()" not in body:
            problems.append("the body extractor stops too early")
        if "a } brace" not in body:
            problems.append("the body extractor eats a string literal")

    # ★ A MISSING METHOD IS "NOT MEASURED", NOT "EMPTY" ★
    if method_body(strip_java_comments(sample), "public boolean nope() {") is not None:
        problems.append("the body extractor invents a method that is not there")

    # ★ THE PUT-VALUE READER MUST FIND THE VALUE ★
    put = put_value('r.put("intentRecognized", hasVerdict ? verdict.isRecognized() : null);',
                     "intentRecognized")
    if "isRecognized" not in put:
        problems.append("the put-value reader cannot read a value")
    if put_value('r.put("other", 1);', "intentRecognized") != "":
        problems.append("the put-value reader invents a value")

    # ★ THE DESKTOP READ PATTERN MUST MATCH THE REAL SHAPE ★
    if not DESK_READ_RE.search("typeof r.intentRecognized === 'boolean'"):
        problems.append("the desktop read pattern cannot see a three-state read")
    if DESK_READ_RE.search("intentRecognized: boolean | null;"):
        problems.append("the desktop read pattern matches a type declaration")
    if DESK_READ_RE.search("typeof r.intentRecognized === 'string'"):
        problems.append("the desktop read pattern matches a read of the wrong type")

    # ★ THE GATE MUST SEE SOMETHING ★
    if len(published_keys('r.put("intentRecognized", 1);')) != 1:
        problems.append("the published-keys reader cannot see a wire key")

    # ★ THE STATEMENTS EXTRACTOR MUST LEAVE THE SIGNATURE OUT ★ the
    #   reader's signature says "boolean | null" -- that is the RETURN
    #   TYPE, and a needle that matched it would be satisfied by the
    #   declaration instead of by the code that reads the wire.
    sig = ('function bool(obj: Record<string, unknown>, key: string): boolean | null {\n'
           '  const v = obj[key];\n'
           '  return typeof v === "boolean" ? v : null;\n'
           '}\n')
    st = statements_of(sig, "function bool(")
    if st is None:
        problems.append("the statements extractor cannot find the reader")
    else:
        if "boolean | null" in st:
            problems.append("the statements extractor kept the signature")
        if not TYPE_TEST_RE.search(st):
            problems.append("the type-test needle cannot see a real type test")
    if TYPE_TEST_RE.search('return v == null ? null : v === true;'):
        problems.append("the type-test needle accepts a read without a type test")

    for p in problems:
        print("  self-check: %-52s FAILED" % p)
    if not problems:
        print("  self-check: the instrument reads what it is supposed to read")
    return not problems


# ------------------------------------------------------------------ reverse
# (label, relative file, old, new, needle)
REVERSE_MUTATIONS = [
    ("1. the old accessor comes back",
     INTENT_REL,
     "public boolean hasDomainSignal() {",
     "public boolean isConfident() {",
     "the-old-accessor-is-gone"),
    ("2. the verdict accessor is gone",
     INTENT_REL,
     "public boolean isRecognized() {",
     "public boolean isRecognizedGone() {",
     "the-two-accessors-exist"),
    ("3. the verdict accessor computes the answer itself",
     INTENT_REL,
     "return hasDomainSignal() || requestsWorkspaceChange;",
     "return kind != Kind.UNCERTAIN || requestsWorkspaceChange;",
     "the-verdict-accessor-is-built-on-the-domain-accessor"),
    ("4. the verdict accessor is the domain accessor renamed",
     INTENT_REL,
     "return hasDomainSignal() || requestsWorkspaceChange;",
     "return hasDomainSignal();",
     "the-verdict-accessor-is-not-the-domain-accessor-renamed"),
    ("5. getState stops publishing the bit",
     METHODS_REL,
     'r.put("intentRecognized", hasVerdict ? verdict.isRecognized() : null);',
     'r.put("intentRecognizedX", hasVerdict ? verdict.isRecognized() : null);',
     "the-bit-travels-on-both-carriers"),
    ("5b. the frame stops publishing the bit",
     METHODS_REL,
     'r.put("intentRecognized", rs.intentRecognized());',
     'r.put("intentRecognizedX", rs.intentRecognized());',
     "the-bit-travels-on-both-carriers"),
    ("6. getState publishes the DOMAIN answer under the verdict's name",
     METHODS_REL,
     "r.put(\"intentRecognized\", hasVerdict ? verdict.isRecognized() : null);",
     "r.put(\"intentRecognized\", hasVerdict ? verdict.hasDomainSignal() : null);",
     "the-published-value-is-the-daemon-s-own-answer"),
    ("7. the engine answers for the classifier",
     ENGINE_REL,
     "ctx.intent().isRecognized()",
     "ctx.intent().hasDomainSignal()",
     "the-engine-asks-the-classifier"),
    ("8. the header's chip carries the reason again",
     TUI_HEADER_REL,
     "verdictChipText(state.verdict, false)",
     "verdictChipText(state.verdict, true)",
     "the-header-chip-carries-the-what-only"),
    ("9. the turn's line is never asked for",
     TUI_REL,
     "const turnLine = verdictTurnLine(verdictRow);",
     "const turnLine = null;",
     "the-reason-travels-with-the-turn"),
    ("9b. the boot path never asks for the turn's line",
     TUI_REL,
     "const bootLine = verdictTurnLine(bootVerdict);",
     "const bootLine = null;",
     "the-verdict-arrives-without-a-turn-too"),
    ("10. the reader turns an absent bit into a 'no'",
     VERDICT_ROWS_REL,
     "return typeof v === \"boolean\" ? v : null;",
     "return v == null ? null : v === true;",
     "the-tui-reader-is-three-state"),
    ("11. the desktop stops reading the bit from one carrier",
     DESK_STORE_REL,
     "typeof r.intentRecognized === 'boolean'",
     "typeof r.intentRecognized === 'string'",
     "the-desktop-reads-the-bit-in-three-states"),
    ("12. the wording of the turn line's own copy changes (MUST STAY GREEN)",
     VERDICT_ROWS_REL,
     'chunks.push(`recognized: ${v.intentRecognized ? "yes" : "no"}`);',
     'chunks.push(`recognised: ${v.intentRecognized ? "y" : "n"}`);',
     ""),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="verdict-recognized-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in ALL_RELS:
            src = root / rel
            if not src.exists():
                print("  X SETUP BROKEN: %s is not there" % rel)
                return 1
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(src, dst)

        for label, rel, old, new, needle in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in "
                      "%s" % (label, rel))
                missed.append(label)
                continue
            path.write_bytes(text.replace(old, new).encode("utf-8"))
            _checked, problems = run_checks(base)
            must_stay_green = "MUST STAY GREEN" in label
            if must_stay_green:
                if problems:
                    print("  X %-56s -> turned RED (it must stay GREEN): %s"
                          % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-56s -> stayed GREEN (as it must)" % label)
            elif not problems:
                print("  X %-56s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(needle in p for p in problems):
                print("  X %-56s -> caught, but NOT by the rule it targets: %s"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-56s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            path.write_bytes(text.encode("utf-8"))

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None)
    ap.add_argument("--reverse", action="store_true")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    print("=== self-check ===")
    if not self_check():
        print("BROKEN: the gauge cannot read what it is supposed to check")
        return 1
    print()
    checked, problems = run_checks(root)
    for p in problems:
        print("  X " + p)
    print()
    if not checked:
        for p in problems:
            print("X %s" % p)
        return 2
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: the verdict-level answer travels, and the reason travels with "
          "the turn (%d invariant(s))" % checked)
    return 0


if __name__ == "__main__":
    sys.exit(main())
