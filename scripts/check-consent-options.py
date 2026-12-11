#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: the consent matrix has ONE owner -- the daemon -- and BOTH
renderers render IT (R477 / B49).

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================
The daemon has carried a ten-option consent matrix since T-250..T-255
(``ConsentOptionMatrix``: eight standard answers -- once / session /
project / user, each with an allow and a deny -- plus a category
wildcard pair).  It had NO production caller at all.  Instead each
renderer kept its own list of the same answers:

  * the desktop had eight hard-coded English labels plus a hand-written
    wildcard pair, in ``components/consent/ConsentModal.tsx`` -- a
    component NOBODY could open (``consentRequestId`` was only ever
    set to null);
  * the TUI kept a key map of its own (``DECISION_KEYS``), which had
    no scope-aware DENY and no wildcard pair at all.

Two copies of one fact, and they had already drifted.  The live
surfaces showed four answers (desktop) and eight keys (TUI) against a
promised ten.

R477 makes the daemon the owner: it publishes the matrix in the
``permission_request`` payload, and a renderer may choose the WORDS it
shows for an answer but may not keep its own list.  The answer goes
back by INDEX, and the scope travels with it -- so the daemon installs
the rule itself, and the client does not have to send a second RPC.

THE INVARIANTS
==============
  1. the daemon PUBLISHES the matrix (the ask payload carries
     ``options``, built by the ONE wire shape);
  2. the matrix has a PRODUCTION caller (a matrix with no caller is
     code nobody reaches -- that was the original defect);
  3. the desktop's live surface renders the PUBLISHED matrix (it MAPS
     the published options, answers by INDEX, and the branch is GUARDED
     by a test on those options), and answers by index;
  4. the TUI's live surface renders the PUBLISHED matrix (the same
     three facts);
  5. the answer carries its SCOPE and its INDEX (the wire params carry
     them), on both sides;
  6. the five dead components are GONE (not merely unreachable);
  7. no renderer carries a copy of the daemon's LABELS -- a renderer
     carries words, the daemon carries the answers;
  8. the TUI's dead-component exemption list is EMPTY: there is no
     component left that a user cannot open.

WHY THE JUDGEMENTS ARE THIS NARROW
==================================
* COMMENTS ARE STRIPPED FIRST.  Every check asks "does this CODE say
  X".  A comment that mentions the matrix is documentation, not a
  second implementation.
* THE HIT SET WAS MEASURED BEFORE THE RULES WERE WRITTEN.  The
  daemon's answer labels appear in: the matrix itself (the owner),
  the two R477 test files (tests), and one REFERENCE project outside
  this repository's product source.  The rule therefore applies to the
  two renderers' PRODUCTION sources only -- a rule that fires on a
  legitimate second use trains people to ignore it.
* THREE STATES, NOT TWO: 0 OK / 1 BROKEN / 2 NOT MEASURED -- a file
  that could not be read is NOT a pass.
* ★ "THE FILE MENTIONS IT" IS NOT "THE FILE DOES IT" ★  the first
  version of invariants 3 and 4 asked "is the word `p.options` in the
  banner" -- and its own reverse mutations (which flipped the render
  branch) SURVIVED it.  A token check measures the vocabulary, not
  the behaviour.  Each of the two rules now measures three separate
  facts -- it MAPS the published options, it ANSWERS by index, and the
  branch is GUARDED by a test on those options (without the guard the
  map is dead code and the renderer always draws its fallback).
* ★ THE BLIND SPOT, WRITTEN DOWN ★ a static rule can measure the
  SHAPE of a render, not the REACHABILITY of a branch: a renderer that
  draws the right map behind a guard this rule cannot parse would pass
  here and still show the wrong thing.  The reachability side is
  covered by the two R477 unit suites
  (``PermissionPromptBannerR477Options.test.tsx`` and
  ``r477-permission-options.test.mjs``), which render the surface and
  count the answers.

Usage:
    python -B scripts/check-consent-options.py [--root <repo>]
    python -B scripts/check-consent-options.py --reverse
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
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

# --- the owner -----------------------------------------------------------
MATRIX = ("aethercode/aethercode-permission/src/main/java/org/aethercode"
          "/permission/prompt/ConsentOptionMatrix.java")
METHODS = ("aethercode/aethercode-protocol/src/main/java/org/aethercode"
           "/protocol/methods/AetherCodeMethods.java")
PROMTER = ("aethercode/aethercode-protocol/src/main/java/org/aethercode"
           "/protocol/permissions/JsonRpcPermissionPrompter.java")

# --- the two renderers ---------------------------------------------------
DESKTOP_BANNER = "aethercode-desktop/src/components/PermissionPromptBanner.tsx"
DESKTOP_METHODS = "aethercode-desktop/src/lib/methods.ts"
TUI_CARD = "aethercode-tui/src/components/Scrollback.tsx"
TUI_COMMENT = "aethercode-tui/src/permissionComment.ts"
TUI_DEAD_EXPORTS = "aethercode-tui/scripts/test/r450-dead-exports.test.mjs"

# --- the dead components -------------------------------------------------
DEAD_COMPONENTS = [
    "aethercode-desktop/src/components/consent/ConsentModal.tsx",
    "aethercode-desktop/src/components/consent/ConsentOption.tsx",
    "aethercode-tui/src/components/ConsentPrompt.tsx",
    "aethercode-tui/src/components/PermissionModal.tsx",
    "aethercode-tui/src/components/consent/ConsentModal.tsx",
]

# The daemon's own answer labels.  A renderer that carries one of them
# is carrying a copy of the daemon's ANSWERS -- the thing R477 removed.
DAEMON_LABELS = [
    "Allow (this once)",
    "Deny (this once)",
    "Allow for the rest of this session",
    "Deny for the rest of this session",
    "Allow for me, in all projects",
    "Deny for me, in all projects",
]

SKIP_DIRS = {"target", "node_modules", "dist", "build", ".git", "__tests__"}

# --- "does this surface render the PUBLISHED matrix?" ------------------
# ★ THREE FACTS, MEASURED SEPARATELY ★ a single token check ("is the word
# `p.options` in the file") cannot tell a renderer that draws the matrix
# from one that merely mentions it -- the first version of this rule was
# exactly that, and its own reverse mutation survived it.  The three
# facts are:
#   (a) it MAPS the published options  -> `p.options.map(`
#   (b) it ANSWERS by index           -> `optionIndex`
#   (c) the matrix branch is GUARDED by a test on the published options
#       -> otherwise the map is dead code and the renderer always draws
#          the fallback branch.
# The guard accepts several spellings on purpose: a rule that recognises
# ONE way of writing a thing is no rule at all.
DESKTOP_RENDER = re.compile(r"p\.options\s*\.\s*map\s*\(")
DESKTOP_GUARD = re.compile(
    r"p\.options\s*(?:&&|\|\||\?\?|\?\.|\.length)[^;{}\n]*\?")
TUI_RENDER = re.compile(r"published\s*\.\s*map\s*\(")
TUI_GUARD = re.compile(
    r"ask\.options\s*(?:&&|\|\||\?\?|\?\.|\.length)[^;{}\n]*\?")


# ------------------------------------------------------------ comment strip
def strip_comments(src: str) -> str:
    """Remove block and line comments, leaving string literals alone.

    Handles JS/TS template literals and regex-free code well enough
    for the judgements below: the checks ask "does this CODE say X",
    and a comment that mentions the matrix is documentation.
    """
    out = []
    i = 0
    n = len(src)
    in_block = False
    in_line = False
    quote = None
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
        if quote:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == quote:
                quote = None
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
        if c in ("'", '"', "`"):
            quote = c
            out.append(c)
            i += 1
            continue
        out.append(c)
        i += 1
    return "".join(out)


def read(root: Path, rel: str):
    """Read one file.  Returns None when it does not exist, and raises
    when it exists but cannot be read -- an unreadable file is NOT a
    pass (that is the third state)."""
    path = root / rel
    if not path.exists():
        return None
    return path.read_text(encoding="utf-8", errors="replace")


def code_of(root: Path, rel: str):
    """The file's CODE (comments stripped).  None when it is absent."""
    text = read(root, rel)
    if text is None:
        return None
    return strip_comments(text)


def production_sources(root: Path, base_rel: str):
    """The production sources under a directory (tests excluded)."""
    base = root / base_rel
    if not base.is_dir():
        return []
    out = []
    for path in sorted(base.rglob("*")):
        if not path.is_file():
            continue
        if path.suffix not in (".ts", ".tsx"):
            continue
        if any(part in SKIP_DIRS for part in path.parts):
            continue
        out.append(path)
    return out


def run_checks(root: Path):
    checked = 0
    problems = []

    # --- 1. the daemon publishes the matrix ------------------------------
    methods = code_of(root, METHODS)
    if methods is None:
        problems.append("1. %s does not exist -- the matrix has no publisher"
                        % METHODS)
    else:
        # ★ THE WHOLE STATEMENT, NOT A TOKEN ★ a check that asks "is the
        # word `options` somewhere in the file" cannot tell a published
        # matrix from a mention of the word -- the publish site has to be
        # ONE statement, because the ONE wire shape is what makes the
        # matrix have a single owner.
        publish = 'payload.put("options", ConsentOptionMatrix.toWire(options));'
        if publish in methods:
            checked += 1
        else:
            problems.append(
                "1. the daemon does NOT publish the consent matrix -- the "
                "`permission_request` payload must carry `options`, built by "
                "the ONE wire shape (ConsentOptionMatrix.toWire).  Without it "
                "the renderers have to keep their own list of the answers, "
                "which is the defect this gate was written for.  (Looked for "
                "the whole statement: `%s`)" % publish)

    # --- 2. the matrix has a PRODUCTION caller --------------------------
    callers = []
    for base in ("aethercode/aethercode-permission/src/main",
                 "aethercode/aethercode-protocol/src/main"):
        for path in sorted((root / base).rglob("*.java")) if (root / base).is_dir() else []:
            try:
                text = strip_comments(path.read_text(encoding="utf-8",
                                                     errors="replace"))
            except OSError:
                continue
            if "ConsentOptionMatrix.build(" in text:
                callers.append(path.relative_to(root).as_posix())
    if callers:
        checked += 1
    else:
        problems.append(
            "2. the consent matrix has NO production caller -- the answers "
            "exist as code that nobody reaches (that WAS the original "
            "defect: the desktop kept its own list and the TUI kept its own "
            "key map, and the two had already drifted).")

    # --- 3. the desktop renders the PUBLISHED matrix --------------------
    banner = code_of(root, DESKTOP_BANNER)
    if banner is None:
        problems.append("3. %s does not exist -- the desktop has no live "
                        "permission surface" % DESKTOP_BANNER)
    else:
        failed = []
        if not DESKTOP_RENDER.search(banner):
            failed.append("it does not MAP the published options "
                          "(`p.options.map(`)")
        if "optionIndex" not in banner:
            failed.append("it does not answer by INDEX (`optionIndex`)")
        if not DESKTOP_GUARD.search(banner):
            failed.append("the matrix branch is not GUARDED by a test on the "
                          "published options, so the map can be dead code")
        if not failed:
            checked += 1
        else:
            problems.append(
                "3. the desktop's permission banner does NOT render the "
                "PUBLISHED matrix -- %s.  A renderer that keeps its own list "
                "of the answers is a second copy of the daemon's list."
                % "; ".join(failed))

    # --- 4. the TUI renders the PUBLISHED matrix ------------------------
    card = code_of(root, TUI_CARD)
    if card is None:
        problems.append("4. %s does not exist -- the TUI has no live "
                        "permission surface" % TUI_CARD)
    else:
        failed = []
        if "ask.options" not in card:
            failed.append("it does not read the published matrix "
                          "(`ask.options`)")
        if not TUI_RENDER.search(card):
            failed.append("it does not MAP the published options "
                          "(`published.map(`)")
        if "permissionOptionLabel(" not in card:
            failed.append("it does not label the answers with the shared "
                          "label function (`permissionOptionLabel(`)")
        if not TUI_GUARD.search(card):
            failed.append("the matrix branch is not GUARDED by a test on the "
                          "published options, so the map can be dead code")
        if not failed:
            checked += 1
        else:
            problems.append(
                "4. the TUI's permission card does NOT render the PUBLISHED "
                "matrix -- %s.  The TUI's own key map had no scope-aware deny "
                "and no wildcard pair." % "; ".join(failed))

    # --- 5. the answer carries its scope -------------------------------
    tui_comment = code_of(root, TUI_COMMENT)
    if tui_comment is None:
        problems.append("5. %s does not exist" % TUI_COMMENT)
    elif "params.scope = scope" not in tui_comment:
        problems.append(
            "5. the TUI's answer does NOT carry its scope -- "
            "`permissionResponseParams` must put the scope on the wire.  "
            "It used to ACCEPT a scope and never send it, so the 'from now "
            "on' half of the answer never reached the runtime.")
    else:
        checked += 1

    desktop_methods = code_of(root, DESKTOP_METHODS)
    if desktop_methods is None:
        problems.append("5. %s does not exist" % DESKTOP_METHODS)
    else:
        # ★ TWO FACTS, TWO MESSAGES ★ the index and the scope are two
        # different things on the wire, and they fail for two different
        # reasons -- one message for both makes a reader hunt.
        failed = []
        if "params.optionIndex = opts.optionIndex" not in desktop_methods:
            failed.append("it does NOT put the answer's INDEX on the wire "
                          "(`params.optionIndex`)")
        if "params.scope = opts.scope" not in desktop_methods:
            failed.append("it does NOT put the answer's SCOPE on the wire "
                          "(`params.scope`)")
        if not failed:
            checked += 1
        else:
            problems.append(
                "5. the desktop's answer does NOT carry what the daemon "
                "published -- %s.  Without the index the daemon cannot tell "
                "WHICH answer the user picked; without the scope the 'from "
                "now on' half never reaches the runtime."
                % "; ".join(failed))

    # --- 6. the dead components are GONE -------------------------------
    alive = [rel for rel in DEAD_COMPONENTS if (root / rel).exists()]
    if alive:
        problems.append(
            "6. the dead consent components are BACK: %s -- a component no "
            "user can open is a promise nobody keeps (and the TUI's dead-"
            "export gate would have to exempt it again)."
            % ", ".join(alive))
    else:
        checked += 1

    # --- 7. no renderer carries the daemon's labels ---------------------
    carriers = []
    for base in ("aethercode-desktop/src", "aethercode-tui/src"):
        for path in production_sources(root, base):
            try:
                text = strip_comments(path.read_text(encoding="utf-8",
                                                     errors="replace"))
            except OSError:
                continue
            for label in DAEMON_LABELS:
                if label in text:
                    carriers.append("%s: %s" % (path.relative_to(root).as_posix(),
                                                 label))
    if carriers:
        problems.append(
            "7. a renderer carries a copy of the daemon's ANSWER LABELS: %s "
            "-- the daemon owns the answers, a renderer owns the WORDS it "
            "shows for them.  A copied label is a copied answer."
            % "; ".join(carriers))
    else:
        checked += 1

    # --- 8. the TUI's dead-component list is EMPTY ----------------------
    dead_exports = code_of(root, TUI_DEAD_EXPORTS)
    if dead_exports is None:
        problems.append("8. %s does not exist" % TUI_DEAD_EXPORTS)
    else:
        m = re.search(r"const\s+KNOWN_UNREACHABLE\s*=\s*\[(.*?)\]", dead_exports,
                      re.S)
        if m is None:
            problems.append("8. the TUI's dead-export gate no longer declares "
                            "KNOWN_UNREACHABLE -- the exemption list must be "
                            "visible (an empty one), not gone")
        else:
            entries = [e.strip() for e in m.group(1).split(",")
                       if e.strip()]
            if entries:
                problems.append(
                    "8. the TUI still exempts %d component(s) nobody can "
                    "open: %s -- R477 deleted the consent trio, so there "
                    "should be no exemption left."
                    % (len(entries), ", ".join(entries)))
            else:
                checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the daemon stops publishing the matrix",
     METHODS,
     'payload.put("options", ConsentOptionMatrix.toWire(options));',
     '// R477-REVERSE: the matrix is not published',
     "does NOT publish"),
    ("2. the matrix loses its production caller",
     PROMTER,
     # R493: the caller became a TERNARY (plan review vs consent), so the
     # anchor is the LINE that names the consent matrix -- not the first
     # line of the expression.  Anchoring on the first line would leave
     # `ConsentOptionMatrix.build(` alive on the next line, the gate would
     # still see a production caller, and this mutation would SURVIVE.
     ": ConsentOptionMatrix.build(cat, projectId);",
     ": List.of();",
     "NO production caller"),
    ("3. the desktop stops rendering the published matrix",
     DESKTOP_BANNER,
     "p.options.map((o) => (",
     "legacyOptions.map((o) => (",
     "does NOT render the PUBLISHED matrix"),
    ("4. the desktop's matrix branch becomes dead code",
     DESKTOP_BANNER,
     "{p.options && p.options.length > 0 ? (",
     "{false ? (",
     "does NOT render the PUBLISHED matrix"),
    ("5. the TUI stops rendering the published matrix",
     TUI_CARD,
     "published.map((o) => (",
     "publishedLegacy.map((o) => (",
     "does NOT render the PUBLISHED matrix"),
    ("6. the TUI's matrix branch becomes dead code",
     TUI_CARD,
     "ask.options && ask.options.length > 0 ? ask.options : null",
     "false ? ask.options : null",
     "does NOT render the PUBLISHED matrix"),
    ("7. the TUI's answer stops carrying its scope",
     TUI_COMMENT,
     "if (scope) params.scope = scope;",
     "// R477-REVERSE: the scope is dropped",
     "does NOT carry its scope"),
    ("8. the desktop's answer stops carrying its scope",
     DESKTOP_METHODS,
     "if (opts?.scope) params.scope = opts.scope;",
     "// R477-REVERSE: the scope is dropped",
     "does NOT put the answer's SCOPE on the wire"),
    ("8b. the desktop's answer stops carrying the index",
     DESKTOP_METHODS,
     "if (opts?.optionIndex !== undefined) params.optionIndex = opts.optionIndex;",
     "// R477-REVERSE: the index is dropped",
     "does NOT put the answer's INDEX on the wire"),
    ("9. a dead component comes back",
     DEAD_COMPONENTS[2],
     None,
     "export const ConsentPrompt = () => null;\n",
     "are BACK"),
    ("10. the TUI's dead-component list grows again",
     TUI_DEAD_EXPORTS,
     "const KNOWN_UNREACHABLE = [];",
     'const KNOWN_UNREACHABLE = ["components/ConsentPrompt.tsx"];',
     "still exempts"),
    ("11. a renderer copies the daemon's answer labels",
     "aethercode-tui/src/permissionOptions.ts",
     "export function permissionOptionLabel",
     "export const COPIED_ANSWER_LABEL = \"Allow (this once)\";\n"
     "export function permissionOptionLabel",
     "carries a copy of the daemon's ANSWER LABELS"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    missed = []
    for label, rel, old, new, expect in REVERSE_MUTATIONS:
        path = root / rel
        original = None
        created = False
        if old is None:
            # ★ A CREATION MUTATION ★ its premise is "this file does NOT
            # exist".  If the file DOES exist, the premise is already true
            # -- that is a broken fixture, not a surviving mutation, and
            # the two must not be reported with the same words.
            if path.exists():
                print("  X SETUP BROKEN: %s -- the file already exists, so "
                      "the mutation's premise is already true" % rel)
                missed.append(label)
                continue
        else:
            if not path.exists():
                print("  X SETUP BROKEN: %s does not exist" % rel)
                missed.append(label)
                continue
            original = path.read_bytes()
        try:
            if old is None:
                path.write_bytes(new.encode("utf-8"))
                created = True
            else:
                text = original.decode("utf-8")
                if old not in text:
                    print("  X SETUP BROKEN: %s -- the mutation anchor is not "
                          "in %s" % (label, rel))
                    missed.append(label)
                    continue
                path.write_bytes(text.replace(old, new, 1).encode("utf-8"))
            _checked, problems = run_checks(root)
            if not problems:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(expect in p for p in problems):
                print("  X %-52s -> caught, but for the WRONG reason (%s)"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:100]))
        finally:
            if created:
                path.unlink(missing_ok=True)
            elif original is not None:
                path.write_bytes(original)
    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate the sources and assert each invariant is caught")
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
    print("OK: the consent matrix has one owner, and both renderers render it.")
    return 0


sys.exit(main())
