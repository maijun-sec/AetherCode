#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""CHECK THE WRITE VOCABULARY -- THE GUARD SPEAKS THE TOOL'S LANGUAGE.

★ THE GAP THIS COMES FROM ★ the peer's gap analysis re-read the hook
article and found that the built-in write-guard edits the tool arguments
IN PLACE: it removed the ``overwrite`` key from the very map the permission
gate evaluates afterwards and the audit trail serialises.

Reading that further turned up the sharper half: the key it removed was
never the tool's key.  ``file_write`` has read ``mode`` (with the values
``overwrite`` / ``append``) since R720; ``overwrite`` was a boolean the
tool's schema never declared.  So:

  * the guard's refusal message taught the model a parameter the tool did
    not read -- the "correct" retry could not reach the state the message
    promised;
  * ONE message served both intents, so a model that meant to APPEND was
    told how to OVERWRITE the file -- the destructive answer to a
    non-destructive intent;
  * and the guard edited a map that two other readers (the permission
    gate, the audit trail) read AFTER it, so the trail stopped matching
    what the model asked for.

⇒ The vocabulary now lives in ONE place (``org.aethercode.core.tool.WriteMode``)
and both readers read it:

  1. ``WriteMode`` declares the key and the two values (the one home).
  2. the guard reads the home (``WriteMode.intent``).
  3. the guard does NOT read the legacy key any more.
  4. the guard does NOT edit the caller's map.
  5. the tool reads the home -- the key is not written a second time.
  6. the guard's refusal message is DERIVED from the home, not written out.
  7. the append refusal never offers a truncation.
  8. the guard's prose never teaches the legacy flag.

THREE STATES, NOT TWO: ``0`` OK, ``1`` BROKEN, ``2`` NOT MEASURED (and
NOT MEASURED is not a pass).

Usage:

    python scripts/check-write-guard-vocabulary.py [--root <repo>]
    python scripts/check-write-guard-vocabulary.py --reverse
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

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

WRITE_MODE = ("aethercode/aethercode-core/src/main/java/org/aethercode/core/tool/"
              "WriteMode.java")
TOOL = ("aethercode/aethercode-tools/src/main/java/org/aethercode/tools/file/"
        "FileWriteTool.java")
HOOK = ("aethercode/aethercode-hooks/src/main/java/org/aethercode/hooks/builtin/"
        "WriteExistingFileGuardHook.java")

ALL_FILES = (WRITE_MODE, TOOL, HOOK)


def strip_comments(src):
    """Remove block and line comments, leaving string literals alone."""
    out = []
    i = 0
    n = len(src)
    in_block = False
    in_line = False
    in_str = False
    in_chr = False
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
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


def read(root, rel):
    p = root / rel
    try:
        return p.read_text(encoding="utf-8"), None
    except Exception as exc:
        return None, str(exc)


def decl_of(text, name):
    """The source of a constant declaration (from its name to the ';').

    ★ THE DECLARATION, NOT THE FILE ★ a file-wide search finds the FIRST
    mention, which is the javadoc -- and the javadoc is prose.  This
    returns the code of the declaration itself.
    """
    m = re.search(re.escape(name) + r"\s*=\s*", text)
    if not m:
        return None
    end = text.find(";", m.end())
    if end < 0:
        return None
    return text[m.start():end + 1]


def run_checks(root):
    problems = []
    checked = 0
    texts = {}
    for rel in ALL_FILES:
        raw, err = read(root, rel)
        if raw is None:
            problems.append("NOT MEASURED: %s could not be read: %s" % (rel, err))
            continue
        texts[rel] = raw
    if len(texts) != len(ALL_FILES):
        return checked, problems

    code = {rel: strip_comments(t) for rel, t in texts.items()}

    # -- 1. the one home --------------------------------------------------
    checked += 1
    for decl in ('public static final String KEY = "mode";',
                 'public static final String OVERWRITE = "overwrite";',
                 'public static final String APPEND = "append";'):
        if decl not in code[WRITE_MODE]:
            problems.append("1. WriteMode does not declare %s -- the vocabulary has no "
                            "single home" % decl)

    # -- 2. the guard reads the home --------------------------------------
    checked += 1
    if "WriteMode.intent(" not in code[HOOK]:
        problems.append("2. the write guard does not read WriteMode -- it decides the "
                        "intent on its own, and the two copies drift")

    # -- 3. the legacy key is gone ----------------------------------------
    checked += 1
    if '"overwrite"' in code[HOOK]:
        problems.append("3. the write guard still names the legacy `overwrite` key -- "
                        "the tool never read it, so the guard must not either")

    # -- 4. the guard does not edit the caller's map -----------------------
    checked += 1
    for bad in ("input.remove(", "input.put("):
        if bad in code[HOOK]:
            problems.append("4. the write guard edits the caller's map (%s) -- the "
                            "permission gate and the audit trail read that map AFTER "
                            "the hooks ran" % bad)

    # -- 5. the tool reads the home ---------------------------------------
    checked += 1
    if "input.get(WriteMode.KEY)" not in code[TOOL]:
        problems.append("5. the write tool does not read WriteMode.KEY -- the key is "
                        "written a second time, and the second copy drifts")
    if '"mode"' in code[TOOL]:
        problems.append("5. the write tool writes the key as a literal -- the key "
                        "belongs to WriteMode only")

    # -- 6. the message is DERIVED from the home --------------------------
    checked += 1
    msg = decl_of(code[HOOK], "BLOCK_MESSAGE")
    if msg is None:
        problems.append("6. the write guard has no BLOCK_MESSAGE -- the model gets no "
                        "recovery hint")
    else:
        if "WriteMode.KEY" not in msg or "WriteMode.OVERWRITE" not in msg:
            problems.append("6. the write guard's refusal message is written out by "
                            "hand -- it must be derived from WriteMode, or the key it "
                            "teaches can drift away from the key the tool reads")

    # -- 7. the append refusal never offers a truncation ------------------
    checked += 1
    append_msg = decl_of(code[HOOK], "BLOCK_MESSAGE_APPEND")
    if append_msg is None:
        problems.append("7. the write guard has no BLOCK_MESSAGE_APPEND -- one message "
                        "serves both intents, so an append is told to overwrite")
    elif "overwrite" in append_msg.lower():
        problems.append("7. the append refusal offers a truncation -- an append "
                        "destroys nothing, so its recovery must not name one")
    elif "file_read" not in append_msg:
        problems.append("7. the append refusal does not say what to do instead -- a "
                        "refusal without its reason is not actionable")

    # -- 8. the prose never teaches the legacy flag ------------------------
    checked += 1
    for legacy in ("overwrite: true", "overwrite=true"):
        if legacy in texts[HOOK]:
            problems.append("8. the write guard's prose still teaches `%s` -- the "
                            "model reads the message, not the schema" % legacy)

    return checked, problems


REVERSE_MUTATIONS = [
    ("1. the home declares the key",
     WRITE_MODE, 'public static final String KEY = "mode";',
     'public static final String KEY = "writeMode";',
     "does not declare"),
    ("2. the guard reads the home",
     HOOK, "WriteMode.intent(input)", "intentOf(input)",
     "does not read WriteMode"),
    ("3. the legacy key comes back",
     HOOK, "WriteMode.Intent intent = WriteMode.intent(input);",
     "WriteMode.Intent intent = WriteMode.intent(input);\n        input.get(\"overwrite\");",
     "legacy `overwrite` key"),
    ("4. the guard edits the caller's map",
     HOOK, "WriteMode.Intent intent = WriteMode.intent(input);",
     "WriteMode.Intent intent = WriteMode.intent(input);\n        input.remove(\"mode\");",
     "edits the caller's map"),
    ("5. the tool writes the key itself",
     TOOL, "input.get(WriteMode.KEY)", "input.get(\"mode\")",
     "writes the key as a literal"),
    ("6. the message is written out by hand",
     HOOK, 'WriteMode.KEY + "=\\"" + WriteMode.OVERWRITE + "\\"`',
     '"mode=\\"overwrite\\""',
     "written out by hand"),
    ("7. the append refusal offers a truncation",
     HOOK, "or (b) use `file_edit` for a targeted change.\";",
     "or (b) use `file_edit` for a targeted change, or pass overwrite to replace "
     "the file.\";",
     "offers a truncation"),
    ("8. the prose teaches the legacy flag",
     HOOK, " * <p>The hook tracks, per-session, the absolute paths the model",
     " * <p>The hook tracks, per-session, the absolute paths the model "
     "(overwrite: true)",
     "prose still teaches"),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="write-guard-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in ALL_FILES:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)

        for label, rel, old, new, expect in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in the file"
                      % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            if not problems:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(expect in p for p in problems):
                print("  X %-52s -> caught, but for the WRONG reason (%s)"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            path.write_text(text, encoding="utf-8")

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught by the rule it claims to test (%d reverse "
          "check(s))" % len(REVERSE_MUTATIONS))
    return 0


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate a copy of the tree and assert each invariant is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    checked, problems = run_checks(root)
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: the write guard speaks the tool's vocabulary, and it does not edit the "
          "caller's arguments.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
