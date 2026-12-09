#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ THE TUI SHOWS THE DAEMON'S VERDICT, AND THE PIN IS THE PIN (R486)

THE DEFECTS THIS GATE WAS WRITTEN FOR
=====================================

1. THE TUI NEVER SHOWED THE VERDICT.  The daemon decides, for every turn,
   what the turn is ABOUT and what the agent MAY do, and it publishes that
   decision -- on the ``run_start`` frame and in ``getState``.  The desktop
   showed it; the TUI showed NOTHING (``intentLabel`` / ``intentReason`` /
   ``profileLabel`` had zero occurrences in the whole TUI source tree).
   => A verdict one renderer shows and the other does not is not a feature
   of the product; it is a feature of that renderer.

2. ``profile`` MEANS TWO THINGS.  ``getState`` publishes ``profile`` = the
   RESOLVED profile (the classifier's choice) and ``profileOverride`` = the
   user's pin.  ``setProfile``'s answer publishes ``profile`` = the PIN and
   no ``profileOverride`` at all.  The reader R482 shipped fell back to
   ``profile`` whenever ``profileOverride`` was missing OR null -- so on a
   ``getState`` answer it reported "you pinned builder" for a session where
   the classifier had merely chosen builder.

★ WHAT THIS GATE MEASURES ★

  1. the daemon's ``getState`` publishes the seven verdict fields;
  2. the daemon's ``run_start`` frame publishes the SAME seven -- so a client
     parses both answers with ONE reader;
  3. the reader reads EXACTLY those seven (nothing invented, nothing
     dropped, and no field declared that is never read);
  4. the frame's pin comes from the SESSION, not from a literal;
  5. the Ink renderer shows the chip;
  6. the line renderer shows the chip;
  7. the client state has ONE owner for the pin;
  8. the pin reader discriminates by KEY PRESENCE;
  9. the TUI reads the verdict from BOTH answers (boot + every frame);
 10. the gate sees something.

★ WHY THE COMMENTS ARE STRIPPED ★ a docstring that says "the frame carries
the pin" is not evidence that it does.  Every source below is read as CODE.

★ WHY EVERY REVERSE CHECK CARRIES THE SENTENCE IT MUST PRODUCE ★ (R484's
Lesson 1846) a mutation caught by an UNRELATED rule proves nothing about
the rule it names => each mutation names the sentence its own rule prints.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-verdict-surface.py [--root <repo>]
    python -B scripts/check-verdict-surface.py --reverse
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

METHODS_REL = ("aethercode/aethercode-protocol/src/main/java/org/"
               "aethercode/protocol/methods/AetherCodeMethods.java")
ENGINE_REL = ("aethercode/aethercode-core/src/main/java/org/"
              "aethercode/core/engine/QueryEngine.java")
VERDICT_ROWS_REL = "aethercode-tui/src/verdictRows.ts"
PROFILE_ROWS_REL = "aethercode-tui/src/profileRows.ts"
STATE_REL = "aethercode-tui/src/state.ts"
TUI_REL = "aethercode-tui/src/tui.tsx"
HEADER_REL = "aethercode-tui/src/components/Header.tsx"
LINE_REL = "aethercode-tui/src/line.ts"

ALL_RELS = (METHODS_REL, ENGINE_REL, VERDICT_ROWS_REL, PROFILE_ROWS_REL,
            STATE_REL, TUI_REL, HEADER_REL, LINE_REL)

# ★ THE SEVEN FIELDS THE VERDICT IS ★ the daemon publishes them in `getState`
# and on the `run_start` frame; the client reads them with one reader.
# ★ R491 ADDED THE SEVENTH ★ `intentRecognized` -- the VERDICT-level answer
# ("did EITHER axis recognise something?"), which the LABEL cannot give: the
# label is the DOMAIN axis's kind, and a turn the CAPABILITY axis recognised
# while the domain axis did not still publishes "未识别".
VERDICT_KEYS = ("intent", "intentLabel", "intentReason", "intentRecognized",
                "profile", "profileLabel", "profileOverride")


# ------------------------------------------------------------------ reading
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


def method_body(text, signature):
    """The body of a method, located by its DECLARATION."""
    i = text.find(signature)
    if i < 0:
        return ""
    j = text.find("{", i)
    if j < 0:
        return ""
    depth = 0
    k = j
    while k < len(text):
        if text[k] == "{":
            depth += 1
        elif text[k] == "}":
            depth -= 1
            if depth == 0:
                break
        k += 1
    return text[j:k + 1]


def branch_body(text, marker):
    """The block of an ``if (...) { ... } else if (...) { ... }`` chain."""
    i = text.find(marker)
    if i < 0:
        return ""
    j = text.find("{", i)
    if j < 0:
        return ""
    depth = 0
    k = j
    while k < len(text):
        if text[k] == "{":
            depth += 1
        elif text[k] == "}":
            depth -= 1
            if depth == 0:
                break
        k += 1
    return text[j:k + 1]


def case_block(text, marker):
    """The statements of a ``case`` arm -- up to the next arm.

    <p>★ NOT a brace block ★ a switch arm may have no braces at all, and
    the brace-scanner would then latch onto the first ``{`` further down
    (an ``if`` inside the arm) and report only that.
    """
    i = text.find(marker)
    if i < 0:
        return ""
    j = text.find("\n    case ", i)
    k = text.find("\n    default", i)
    ends = [x for x in (j, k) if x >= 0]
    if not ends:
        return text[i:]
    return text[i:min(ends)]


def published_keys(body):
    """The wire keys a Java body publishes."""
    return set(re.findall(r'\.put\(\s*"([^"]+)"', body))


def ts_object_fields(src, name):
    """The ``key: "value"`` pairs of a TS object literal, or None."""
    m = re.search(r"export const %s\s*=\s*\{" % re.escape(name), src)
    if not m:
        return None
    j = src.find("{", m.end() - 1)
    if j < 0:
        return None
    depth = 0
    k = j
    while k < len(src):
        if src[k] == "{":
            depth += 1
        elif src[k] == "}":
            depth -= 1
            if depth == 0:
                break
        k += 1
    region = src[j:k]
    return dict(re.findall(r'(\w+)\s*:\s*"([^"]*)"', region))


def interface_body(src, name):
    """The body of a TS ``interface``."""
    m = re.search(r"export interface %s\s*\{" % re.escape(name), src)
    if not m:
        return ""
    j = src.find("{", m.end() - 1)
    if j < 0:
        return ""
    depth = 0
    k = j
    while k < len(src):
        if src[k] == "{":
            depth += 1
        elif src[k] == "}":
            depth -= 1
            if depth == 0:
                break
        k += 1
    return src[j:k + 1]


def read(root, rel):
    """The CODE of a source file, or None when it cannot be read."""
    try:
        raw = (root / rel).read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError):
        return None
    if rel.endswith(".java"):
        return strip_java_comments(raw)
    return strip_ts_comments(raw)


# ------------------------------------------------------------------ checks
def run_checks(root):
    problems = []
    checked = 0

    sources = {}
    for rel in ALL_RELS:
        code = read(root, rel)
        if code is None:
            return 0, ["NOT MEASURED: cannot read %s" % rel]
        sources[rel] = code

    methods = sources[METHODS_REL]
    engine = sources[ENGINE_REL]
    verdict_rows = sources[VERDICT_ROWS_REL]
    profile_rows = sources[PROFILE_ROWS_REL]
    state = sources[STATE_REL]
    tui = sources[TUI_REL]
    header = sources[HEADER_REL]
    line = sources[LINE_REL]

    # ---- 1. getState publishes the seven ---------------------------------
    state_body = method_body(methods, "public Object getState(")
    if not state_body:
        problems.append("1. NOT MEASURED: `AetherCodeMethods.getState` could not "
                        "be located -- the judgement would be vacuous")
    else:
        checked += 1
        keys = published_keys(state_body)
        missing = [k for k in VERDICT_KEYS if k not in keys]
        if missing:
            problems.append(
                "1. getState no longer publishes %s -- the client would have "
                "nothing to show, and the verdict it showed would be its own "
                "guess" % missing)

    # ---- 2. the run_start frame publishes the SAME seven ------------------
    frame_body = branch_body(methods, "ev instanceof StreamEvent.RunStart rs")
    if not frame_body:
        problems.append("2. NOT MEASURED: the `run_start` branch of "
                        "`eventToMap` could not be located")
    else:
        checked += 1
        keys = published_keys(frame_body)
        missing = [k for k in VERDICT_KEYS if k not in keys]
        if missing:
            problems.append(
                "2. the run_start frame no longer publishes %s -- the two "
                "answers no longer have the same shape, so a client needs a "
                "reader per answer and the two drift" % missing)

    # ---- 3. the reader reads exactly those seven --------------------------
    fields = ts_object_fields(verdict_rows, "VERDICT_WIRE_FIELDS")
    if fields is None:
        problems.append("3. NOT MEASURED: `VERDICT_WIRE_FIELDS` could not be "
                        "read -- the reader's vocabulary is invisible")
    else:
        checked += 1
        declared = set(fields.values())
        missing = [k for k in VERDICT_KEYS if k not in declared]
        invented = sorted(declared - set(VERDICT_KEYS))
        if missing:
            problems.append(
                "3. the reader neither reads nor names %s -- a dropped field "
                "has to be named" % missing)
        if invented:
            problems.append(
                "3. the reader reads %s, which the daemon does not publish -- "
                "the reader is reading a field that does not exist" % invented)
        # a declared field that is never READ is a field nobody looks at
        reader_body = method_body(verdict_rows, "export function readVerdict(")
        if not reader_body:
            problems.append("3. NOT MEASURED: `readVerdict` could not be "
                            "located")
        else:
            unread = sorted(
                k for k, v in fields.items()
                if ("VERDICT_WIRE_FIELDS.%s" % v) not in reader_body
                and ('"%s"' % v) not in reader_body)
            if unread:
                problems.append(
                    "3. the reader declares %s and never reads it -- a field "
                    "nobody reads is a field nobody checks" % unread)

    # ---- 4. the frame's pin comes from the session ----------------------
    checked += 1
    if "profileOverride" not in engine:
        problems.append(
            "4. the engine never mentions `profileOverride` -- the frame "
            "cannot say whether the profile was pinned")
    elif "appState.profileOverride()" not in engine:
        problems.append(
            "4. the frame's pin does not come from the session's state -- a "
            "pin written into the frame is a pin that can disagree with the "
            "daemon")

    # ---- 5. the Ink renderer shows the chip -----------------------------
    # ★ THE CALL, NOT THE WORD ★ a renderer that merely NAMES the chip
    # builder in a comment or an import is not a renderer that shows the
    # chip.
    checked += 1
    if not re.search(r"verdictChipText\s*\(", header):
        problems.append(
            "5. the Ink header does not render the verdict chip -- a "
            "mis-classified turn is invisible in the terminal")

    # ---- 6. the line renderer shows the chip ----------------------------
    checked += 1
    if not re.search(r"verdictChipText\s*\(", line):
        problems.append(
            "6. the line renderer does not render the verdict chip -- the "
            "verdict would exist only in one renderer")

    # ---- 7. ONE owner for the pin in the client state -------------------
    checked += 1
    iface = interface_body(state, "State")
    if not iface:
        problems.append("7. NOT MEASURED: the `State` interface could not be "
                        "located")
    elif re.search(r"\bprofileOverride\s*:", iface):
        problems.append(
            "7. the client state carries a SECOND copy of the pin "
            "(`profileOverride`) beside the verdict's own -- two fields for "
            "one fact are two copies that drift")

    # ---- 8. the pin reader discriminates by KEY PRESENCE ----------------
    checked += 1
    reader = method_body(profile_rows, "export function readProfileOverride(")
    if not reader:
        problems.append("8. NOT MEASURED: `readProfileOverride` could not be "
                        "located")
    elif "hasOwnProperty" not in reader:
        problems.append(
            "8. the pin reader does not test for the KEY's presence -- it "
            "falls back to `profile`, and `profile` is the RESOLVED profile "
            "in `getState`, so a session nobody pinned would read as pinned")
    elif "profileOverride" not in reader:
        problems.append(
            "8. the pin reader never mentions `profileOverride` -- it reads "
            "the wrong field")

    # ---- 9. the TUI reads the verdict from BOTH answers -----------------
    checked += 1
    run_start_branch = case_block(tui, 'case "run_start":')
    if not run_start_branch:
        problems.append("9. NOT MEASURED: the TUI's `run_start` branch could "
                        "not be located")
    elif "readVerdict" not in run_start_branch:
        problems.append(
            "9. the TUI does not read the verdict off the run_start frame -- "
            "the header would show the verdict of a turn that has not "
            "started")
    elif "hasVerdict" not in run_start_branch:
        # ★ A RUN WITHOUT A VERDICT MUST NOT ERASE THE LAST ONE ★ a
        # subagent's inner loop emits a run_start with no verdict; the
        # desktop's store already has this guard (`if (k || p)`), so the
        # TUI has to have it too -- otherwise a subagent wipes the user's
        # turn's verdict in the middle of the run.
        problems.append(
            "9. the TUI replaces the verdict on every run_start -- a "
            "subagent's inner run carries no verdict, and it would ERASE "
            "the user's turn's verdict in the middle of the run")
    elif "readVerdict" not in tui:
        problems.append(
            "9. the TUI never reads the verdict -- the daemon publishes it "
            "and nobody looks at it")

    # ---- 10. the gate sees something ------------------------------------
    checked += 1
    if len(verdict_rows.strip()) < 2000:
        problems.append("10. the reader module looks empty -- the search "
                        "scope is wrong")

    return checked, problems


# ------------------------------------------------------------------ reverse
# (label, relative file, old, new, needle)
REVERSE_MUTATIONS = [
    ("1. getState stops publishing the pin",
     METHODS_REL,
     'r.put("profileOverride", target.appState().profileOverride());',
     'r.put("profileOverrideX", target.appState().profileOverride());',
     "getState no longer publishes"),
    ("2. the run_start frame stops publishing the reason",
     METHODS_REL,
     'r.put("intentReason", rs.intentReason());',
     'r.put("intentReasonX", rs.intentReason());',
     "run_start frame no longer publishes"),
    ("3. the reader drops a field the daemon publishes",
     VERDICT_ROWS_REL,
     '  intentReason: "intentReason",\n',
     '',
     "neither reads nor names"),
    ("4. the frame's pin is a literal",
     ENGINE_REL,
     'final String profileOverride = appState.profileOverride();',
     'final String profileOverride = "researcher";',
     "does not come from the session"),
    ("5. the Ink header stops showing the chip",
     HEADER_REL,
     '  const chipText = verdictChipText(state.verdict, false);\n',
     '  const chipText = "";\n',
     "Ink header does not render"),
    ("6. the line renderer stops showing the chip",
     LINE_REL,
     '  const verdict = verdictChipText(state.verdict, true);\n',
     '  const verdict = "";\n',
     "line renderer does not render"),
    ("7. the client state grows a second copy of the pin",
     STATE_REL,
     "  verdict: VerdictRow;",
     "  verdict: VerdictRow;\n  profileOverride: string | null;",
     "SECOND copy of the pin"),
    ("8. the pin reader stops testing for the key",
     PROFILE_ROWS_REL,
     "  if (Object.prototype.hasOwnProperty.call(obj, key)) {",
     "  if (false) {",
     "does not test for the KEY"),
    ("9. the TUI stops reading the frame's verdict",
     TUI_REL,
     '      const verdictRow = readVerdict(ev);\n',
     '',
     "does not read the verdict off the run_start frame"),
    ("9b. the TUI stops guarding against a verdict-less run",
     TUI_REL,
     '      if (hasVerdict(verdictRow)) {\n',
     '      if (true) {\n',
     "ERASE"),
    ("10. the wording of the chip's own copy changes (MUST STAY GREEN)",
     VERDICT_ROWS_REL,
     '    intent: intentLabel ? `intent: ${intentLabel}` : "",',
     '    intent: intentLabel ? `verdict: ${intentLabel}` : "",',
     ""),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="verdict-surface-rev-") as tmp:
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
            # ★ EVERY occurrence is mutated ★ an anchor that appears twice
            # and is changed once leaves the other copy alive.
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


def self_check():
    """The gauge must measure something before it is allowed to pass."""
    probes = [
        ("published_keys reads the wire keys",
         published_keys('r.put("a", 1); r.put("b", 2);') == {"a", "b"}),
        ("branch_body finds the run_start branch",
         '"intent"' in branch_body(
             'if (ev instanceof StreamEvent.RunStart rs) { r.put("intent", 1); }'
             ' else if (x) { }', "ev instanceof StreamEvent.RunStart rs")),
        ("ts_object_fields reads the wire names",
         ts_object_fields('export const X = { a: "one", b: "two" };', "X")
         == {"a": "one", "b": "two"}),
        ("the seven verdict fields are the ones the daemon publishes",
         len(VERDICT_KEYS) == 7 and "profileOverride" in VERDICT_KEYS
         and "intentRecognized" in VERDICT_KEYS),
    ]
    ok = True
    for name, got in probes:
        print("  self-check: %-46s %s" % (name, "OK" if got else "FAILED"))
        if not got:
            ok = False
    return ok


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
    print("OK: the TUI shows the daemon's verdict, and the pin is the pin "
          "(%d invariant(s))" % checked)
    return 0


if __name__ == "__main__":
    sys.exit(main())
