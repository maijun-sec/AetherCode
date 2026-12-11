#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""CHECK THE PREVIEW'S REASON CODES -- THE DAEMON SAYS WHICH, THE RENDERER SAYS WHAT.

★ THE GAP THIS COMES FROM ★ the peer's gap analysis re-read the checkpoint
article and found that the desktop's rewind menu shows the daemon's ENGLISH
sentence inside a CHINESE one: 不知道（not restorable）.  The reason a preview
could not be computed is a fact about the file; the wording belongs to whoever
shows it, and the daemon is not the one showing it.

Re-reading that turned up a second, quieter copy: the daemon also published an
English sentence with the file list's COVERAGE -- and NOBODY READ IT (the
desktop builds its own Chinese sentence from the two machine-readable fields,
and the TUI does not show the coverage at all).  The desktop's mock even kept a
copy of that sentence: a copy of a copy.

⇒ The reason is now a CODE (plus a parameter), and the words are the
renderer's:

  1. the codes are declared in ONE place -- the daemon's enum;
  2. the three vocabularies agree -- daemon, TUI, desktop;
  3. the store's preview factory takes a CODE, never a sentence;
  4. the wire publishes the code, and NOT the sentence;
  5. the wire publishes the reason's PARAMETER beside it;
  6. the coverage wire carries no sentence at all;
  7. the desktop's wire type declares the codes, and not the old field;
  8. the desktop builds its wording FROM the code;
  9. the TUI reads the code, and not the old field;
 10. the TUI's hand-written fallback copy is gone from the whole package;
 11. the desktop's mock mirrors the daemon's shape.

THREE STATES, NOT TWO: ``0`` OK, ``1`` BROKEN, ``2`` NOT MEASURED (and NOT
MEASURED is not a pass).

Usage:

    python scripts/check-preview-note-codes.py [--root <repo>]
    python scripts/check-preview-note-codes.py --reverse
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
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

PREVIEW_NOTE = ("aethercode/aethercode-core/src/main/java/org/aethercode/core/"
                "transcript/PreviewNote.java")
STORE = ("aethercode/aethercode-core/src/main/java/org/aethercode/core/"
         "transcript/CodeCheckpointStore.java")
METHODS = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/"
           "methods/AetherCodeMethods.java")
DESKTOP_NOTES = "aethercode-desktop/src/lib/checkpointNotes.ts"
DESKTOP_TYPES = "aethercode-desktop/src/lib/methods.ts"
DESKTOP_MENU = "aethercode-desktop/src/components/CheckpointMenu.tsx"
DESKTOP_MOCK = "aethercode-desktop/src/rpc/MockRpcServer.ts"
TUI_NOTES = "aethercode-tui/src/checkpointNotes.ts"
TUI_PREVIEW = "aethercode-tui/src/checkpointPreview.ts"
TUI_SRC = "aethercode-tui/src"

ALL_FILES = (PREVIEW_NOTE, STORE, METHODS, DESKTOP_NOTES, DESKTOP_TYPES,
             DESKTOP_MENU, DESKTOP_MOCK, TUI_NOTES, TUI_PREVIEW)

# ★ THE SENTENCES THE DAEMON USED TO SEND ★ they are the prose this round
# removes.  Only the DISTINCTIVE one is banned package-wide: "unreadable"
# and "already gone" are ordinary English words that this repository uses
# in unrelated places, and a ban that fires on those is a ban that gets
# switched off.
PROSE_BANNED = ("not restorable",)


# --------------------------------------------------------------- comment strip
def strip_comments(src):
    """Remove block and line comments, leaving string literals alone.

    ★ TEMPLATE LITERALS COUNT AS STRINGS ★ the TypeScript files here use
    backticks, and a template literal can hold an apostrophe ("the daemon's
    answer").  A stripper that treats that apostrophe as the start of a
    string swallows the rest of the file looking for the partner.
    """
    out = []
    i = 0
    n = len(src)
    in_block = False
    in_line = False
    in_str = False
    in_chr = False
    in_tpl = False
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
        if in_tpl:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == "`":
                in_tpl = False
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
        if c == "`":
            in_tpl = True
            out.append(c)
            i += 1
            continue
        out.append(c)
        i += 1
    return "".join(out)


def body_after(text, start):
    """Return the text of a brace-delimited body starting at/after ``start``."""
    i = text.find("{", start)
    if i < 0:
        return None
    depth = 0
    j = i
    while j < len(text):
        if text[j] == "{":
            depth += 1
        elif text[j] == "}":
            depth -= 1
            if depth == 0:
                return text[i + 1:j]
        j += 1
    return None


def read(root, rel):
    p = root / rel
    try:
        return p.read_text(encoding="utf-8"), None
    except Exception as exc:
        return None, str(exc)


def java_codes(text):
    """The wire codes the daemon's enum declares."""
    return set(re.findall(r'\(\s*"([a-z_]+)"\s*\)', text))


def ts_codes(text):
    """The wire codes a TypeScript leaf module declares.

    ★ SCOPED TO THE TABLE ★ the file also declares the LINK KINDS
    (symlink / hardlink), and those are parameters, not reasons.
    """
    m = re.search(r"PREVIEW_NOTE_STATUS\s*=\s*\{", text)
    if not m:
        return None
    body = body_after(text, m.end() - 1)
    if body is None:
        return None
    return set(re.findall(r':\s*["\']([a-z_]+)["\']', body))


def tui_src_files(root):
    """Every TypeScript file in the TUI package's ``src``."""
    base = root / TUI_SRC
    if not base.is_dir():
        return []
    out = []
    for dp, dn, fn in os.walk(base):
        dn[:] = [d for d in dn if d not in ("node_modules", "dist")]
        for f in fn:
            if f.endswith((".ts", ".tsx")):
                out.append(Path(dp) / f)
    return out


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

    # -- 1. the codes are declared in ONE place --------------------------
    checked += 1
    daemon_codes = java_codes(code[PREVIEW_NOTE])
    if not daemon_codes:
        problems.append("1. the daemon's enum declares no wire code -- the vocabulary has "
                        "no single home")
    for expected in ("skipped_link", "already_gone", "unreadable", "not_restorable"):
        if expected not in daemon_codes:
            problems.append("1. the daemon's enum does not declare `%s`" % expected)

    # -- 2. the three vocabularies agree --------------------------------
    checked += 1
    tui_codes = ts_codes(code[TUI_NOTES])
    desktop_codes = ts_codes(code[DESKTOP_NOTES])
    if tui_codes is None:
        problems.append("2. the TUI's leaf module has no PREVIEW_NOTE_STATUS table")
    elif tui_codes != daemon_codes:
        problems.append("2. the TUI names %s while the daemon publishes %s -- a code the "
                        "TUI does not know is a reason the user cannot read"
                        % (sorted(tui_codes), sorted(daemon_codes)))
    if desktop_codes is None:
        problems.append("2. the desktop's leaf module has no PREVIEW_NOTE_STATUS table")
    elif desktop_codes != daemon_codes:
        problems.append("2. the desktop names %s while the daemon publishes %s"
                        % (sorted(desktop_codes), sorted(daemon_codes)))

    # -- 3. the store's factory takes a CODE -----------------------------
    checked += 1
    calls = re.findall(r"FilePreview\.unknown\(([^;]*?)\);", code[STORE])
    if not calls:
        problems.append("3. the store has no FilePreview.unknown call -- the preview "
                        "cannot say why it is unknown")
    for call in calls:
        args = [a.strip() for a in call.split(",")]
        if len(args) < 2 or not args[1].startswith("PreviewNote."):
            problems.append("3. the store builds a preview with %s -- the reason must be "
                            "a CODE, or the renderer has nothing to translate"
                            % (args[1] if len(args) > 1 else call))

    # -- 4. the wire publishes the code, NOT the sentence -----------------
    checked += 1
    if 'pm.put("noteStatus"' not in code[METHODS]:
        problems.append("4. the wire does not publish the reason code -- the renderer "
                        "would have nothing to name")
    if 'pm.put("note"' in code[METHODS]:
        problems.append("4. the wire still publishes a sentence -- it cannot be "
                        "translated, only copied")

    # -- 5. the wire publishes the PARAMETER -----------------------------
    checked += 1
    if 'pm.put("noteDetail"' not in code[METHODS]:
        problems.append("5. the wire does not publish the reason's parameter -- a link "
                        "without its kind is half a reason")

    # -- 6. the coverage wire carries no sentence -------------------------
    checked += 1
    if 'cov.put("note"' in code[METHODS]:
        problems.append("6. the coverage wire publishes a sentence nobody reads -- a "
                        "second copy of a fact the clients already have")

    # -- 7. the desktop's wire type declares the codes --------------------
    checked += 1
    if "noteStatus" not in code[DESKTOP_TYPES]:
        problems.append("7. the desktop's wire type does not declare the reason code")
    if "noteDetail" not in code[DESKTOP_TYPES]:
        problems.append("7. the desktop's wire type does not declare the parameter")
    if re.search(r"\bnote\??:\s*string\s*\|\s*null;", code[DESKTOP_TYPES]):
        problems.append("7. the desktop's wire type still declares the old `note` field "
                        "-- the sentence the daemon used to send")

    # -- 8. the desktop builds its wording FROM the code ------------------
    checked += 1
    if "previewNoteText(" not in code[DESKTOP_MENU]:
        problems.append("8. the desktop's menu does not build its wording from the code "
                        "-- it spells the reasons out itself, and the two drift")
    if re.search(r"\bf\.note\b", code[DESKTOP_MENU]):
        problems.append("8. the desktop's menu still reads the old `note` field")

    # -- 9. the TUI reads the code ---------------------------------------
    checked += 1
    if "fr.noteStatus" not in code[TUI_PREVIEW]:
        problems.append("9. the TUI's preview does not read the reason code")
    if re.search(r"\bfr\.note\b", code[TUI_PREVIEW]):
        problems.append("9. the TUI's preview still reads the old `note` field")

    # -- 10. the TUI's hand-written fallback copy is gone -----------------
    checked += 1
    offenders = []
    for path in tui_src_files(root):
        try:
            text = strip_comments(path.read_text(encoding="utf-8"))
        except Exception:
            continue
        for phrase in PROSE_BANNED:
            if phrase in text:
                offenders.append("%s (%s)" % (os.path.relpath(path, root), phrase))
    if offenders:
        problems.append("10. the TUI still carries the daemon's old sentences: %s -- a "
                        "renderer that guesses a reason is making the fact up"
                        % ", ".join(offenders))

    # -- 11. the mock mirrors the daemon ---------------------------------
    checked += 1
    if "noteStatus" not in code[DESKTOP_MOCK]:
        problems.append("11. the desktop's mock does not declare the reason code -- a "
                        "test would run against a shape no daemon ever sends")
    if re.search(r"\bnote\??:\s*string\s*\|\s*null;", code[DESKTOP_MOCK]):
        problems.append("11. the desktop's mock still declares the old `note` field")

    return checked, problems


REVERSE_MUTATIONS = [
    ("1. the daemon's enum loses a code",
     PREVIEW_NOTE, 'SKIPPED_LINK("skipped_link"),', 'SKIPPED_LINK("skipped_link_v2"),',
     "does not declare"),
    ("2. the TUI renames a code",
     TUI_NOTES, 'NOT_RESTORABLE: "not_restorable",', 'NOT_RESTORABLE: "not_restorable_v2",',
     "the TUI names"),
    ("3. the store builds a preview with a sentence",
     STORE, "PreviewNote.UNREADABLE, null", '"unreadable", null',
     "the reason must be a CODE"),
    ("4. the wire publishes the sentence again",
     METHODS, 'pm.put("noteStatus"', 'pm.put("note"',
     "the wire still publishes a sentence"),
    ("5. the wire drops the parameter",
     METHODS, 'pm.put("noteDetail"', 'pm.put("noteDetailDropped"',
     "does not publish the reason's parameter"),
    ("6. the coverage wire grows a sentence",
     METHODS, 'cov.put("shellCovered", shellCovered);',
     'cov.put("shellCovered", shellCovered);\n        cov.put("note", "the file list covers '
     'every write channel");',
     "the coverage wire publishes a sentence"),
    ("7. the desktop's type keeps the old field",
     DESKTOP_TYPES, "noteStatus?: string | null;", "note?: string | null;",
     "still declares the old `note` field"),
    ("8. the desktop reads the old field again",
     DESKTOP_MENU, "previewNoteText(f.noteStatus, f.noteDetail)", "f.note",
     "still reads the old `note` field"),
    ("9. the TUI reads the old field again",
     TUI_PREVIEW, "fr.noteStatus", "fr.note",
     "still reads the old `note` field"),
    ("10. the TUI's fallback copy comes back",
     TUI_NOTES, "export function previewNoteText(",
     'export const OLD_FALLBACK = "not restorable";\nexport function previewNoteText(',
     "still carries the daemon's old sentences"),
    ("11. the mock keeps a copy of the old shape",
     DESKTOP_MOCK, "noteStatus?: string | null; noteDetail?: string | null;",
     "noteStatus?: string | null; noteDetail?: string | null; note: string | null;",
     "still declares the old `note` field"),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="preview-note-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in ALL_FILES:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)
        # the TUI's whole src tree, because rule 10 scans the package
        tui_dst = base / TUI_SRC
        shutil.copytree(root / TUI_SRC, tui_dst, dirs_exist_ok=True)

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
    print("OK: the daemon says WHICH reason, each renderer says what it is called, and "
          "no sentence crosses the wire.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
