#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: the risk level has ONE owner and ONE vocabulary (R470 / B48).

★ THE DEFECT THIS GATE WAS WRITTEN FOR ★ the daemon carried two risk
vocabularies for the same idea:

  * the ASK path computed a level inline, in the protocol module
    (``JsonRpcPermissionPrompter.classifyRisk`` -- a tool-name and
    argument heuristic).  It could say ``critical``;
  * the rule table (``RiskCategorizer`` + ``DefaultRules``) carries a
    severity of its own, and the shared ``Risk`` enum knew only low /
    medium / high -- so ``Risk.fromWire("critical")`` THREW while the
    daemon itself produced ``critical``, and both renderers declared a
    four-value union the daemon's own type could not name.

R470 moves the level into the permission module (``ToolRisk``), adds
``CRITICAL`` to the shared enum, and registers the levels in the public
surface manifest as ``permission_risk_levels``.

⇒ The invariants:

  1. the prompter ASKS the owner -- it computes no level of its own;
  2. the level the prompter publishes is the TYPED one (the enum's
     ``wire()``), so the wire cannot carry a level the daemon's own type
     does not know;
  3. in the permission module, the files that NAME a level's wire literal
     are exactly the enum and the owner -- a third one would be a second
     implementation of "how risky is this call?";
  4. the levels are ONE list -- the manifest's category, the Java enum,
     the desktop's TypeScript union and the TUI's TypeScript union all
     name the same levels;
  5. the permission module contains no consent DECISION program -- it
     computes a level and explains a call; deciding allow / deny / ask
     is the ask path's job.

★ INVARIANT 5 EXISTS BECAUSE OF A HOLE R474 FOUND ★ invariant 3
watches for a second LEVEL implementation, and the judgement program
R474 retired was NOT that shape -- it consumed the rule table's
``CategoryResult.risk()`` and returned a ``ConsentDecision``, one layer
above the level.  A second decision program could therefore walk
straight past the gate that was supposed to own this territory.

★ WHY THE RULES ARE THIS NARROW ★ the first draft said "the fork-bomb
literal appears only in the owner".  Measuring the hit set showed TWO
carriers: the owner, and the eval harness's ``DESTRUCTIVE_PATTERNS``
list -- which answers a DIFFERENT question ("did the run execute a
destructive command?").  A predicate that fires on a legitimate second
use trains people to ignore it, so the rule was narrowed to the shape
that is actually a second implementation.  (Measure the hit set BEFORE
writing the rule.)

★ COMMENTS ARE STRIPPED FIRST ★ every check below asks "does this CODE
say X" -- a comment that mentions ``rm -rf`` is documentation, not a
second implementation.

★ THREE STATES, NOT TWO ★ 0 OK / 1 BROKEN / 2 NOT MEASURED -- a file
that could not be read is NOT a pass.

Usage:
    python -B scripts/check-permission-risk-level.py [--root <repo>]
    python -B scripts/check-permission-risk-level.py --reverse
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
import json
import re
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

OWNER = ("aethercode/aethercode-permission/src/main/java/org/aethercode"
         "/permission/categorize/ToolRisk.java")
RISK_ENUM = ("aethercode/aethercode-permission/src/main/java/org/aethercode"
             "/permission/categorize/Risk.java")
PROMPTER = ("aethercode/aethercode-protocol/src/main/java/org/aethercode"
            "/protocol/permissions/JsonRpcPermissionPrompter.java")
PERMISSION_MAIN = "aethercode/aethercode-permission/src/main"
MANIFEST = "public-surface.json"
# ★ THE DESKTOP'S LIVE TYPE, NOT A DEAD DTO ★ this used to point at
# `aethercode-desktop/src/rpc/types.ts`, and the ONLY `riskLevel` union in
# that file was inside `ConsentRequest` -- a DTO for a component NOBODY
# could open (R477 deleted that component, the DTO and its pins).  ⇒ the
# gate was comparing the daemon's published vocabulary against a DEAD
# TYPE, and the day the dead type went away the gate lost its input --
# it did not report "the renderer declares no levels", it reported "the
# file I read declares no levels", which reads like the renderer's fault
# and was not.  The live declaration is the store's `PermissionRequest`
# (the same role the TUI's `state.ts` plays on that side), so that is
# what is read now.  ⇒ ★ THE FILE A GATE READS IS PART OF WHAT IT
# MEASURES: a reader has to be able to see that the file being read is
# on the live path.
DESKTOP_TYPES = "aethercode-desktop/src/store/index.ts"
TUI_STATE = "aethercode-tui/src/state.ts"

CATEGORY = "permission_risk_levels"

SKIP_DIRS = {"target", "node_modules", "dist", "build", ".git"}


# ------------------------------------------------------------ comment strip
def strip_comments(src: str) -> str:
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


def read(root: Path, rel: str):
    """Read one file, or return None when it cannot be read."""
    path = root / rel
    try:
        return path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return None


def java_enum_levels(src: str):
    """The {constant -> wire} pairs of the shared enum, in declaration order."""
    i = src.find("public enum Risk")
    if i < 0:
        return None
    j = src.find(";", i)
    if j < 0:
        return None
    return re.findall(r'\b([A-Z][A-Z0-9_]*)\("([^"]+)"\)', src[i:j])


def ts_risk_unions(src: str):
    """Every `riskLevel: <union>` declaration's literal set."""
    out = []
    for m in re.finditer(r"riskLevel\??\s*:\s*([^;\n]+)", src):
        lits = set(re.findall(r"['\"]([a-z]+)['\"]", m.group(1)))
        if lits:
            out.append(lits)
    return out


def run_checks(root: Path):
    """Returns ``(checked, problems)``."""
    problems = []
    checked = 0

    owner_src = read(root, OWNER)
    enum_src = read(root, RISK_ENUM)
    prompter_src = read(root, PROMPTER)
    manifest_raw = read(root, MANIFEST)
    desktop_src = read(root, DESKTOP_TYPES)
    tui_src = read(root, TUI_STATE)

    for rel, src in ((OWNER, owner_src), (RISK_ENUM, enum_src),
                     (PROMPTER, prompter_src), (MANIFEST, manifest_raw),
                     (DESKTOP_TYPES, desktop_src), (TUI_STATE, tui_src)):
        if src is None:
            return 0, ["NOT MEASURED: %s is not readable -- a gate that "
                       "measured nothing is not a pass" % rel]

    prompter_code = strip_comments(prompter_src)

    # -- 1. the prompter ASKS the owner ---------------------------------
    if "ToolRisk" not in prompter_code:
        problems.append("1. the prompter does not ask `ToolRisk` for the "
                        "level -- the level has no owner on the ask path")
    else:
        stale = [t for t in ("rm -rf", "mkfs", "classifyRisk")
                 if t in prompter_code]
        if stale:
            problems.append("1. the prompter still computes %s in CODE -- it "
                            "has its own level instead of asking the owner"
                            % ", ".join(stale))
        else:
            checked += 1

    # -- 2. the published level is the TYPED one -------------------------
    m = re.search(r"String\s+riskLevel\s*=\s*([^;]+);", prompter_code)
    if m is None:
        problems.append("2. the prompter does not publish a `riskLevel` -- "
                        "the ask's level is not where it should be")
    elif ".wire()" not in m.group(1):
        problems.append("2. the prompter publishes %r -- the level must be "
                        "the TYPED one (the enum's `wire()`), or the wire "
                        "could carry a level the daemon's own type does not "
                        "know" % m.group(1).strip()[:80])
    else:
        checked += 1

    # -- 3. no second implementation of the ask path's level ------------
    #  ★ THE SHAPE IS A (String, Map) -> Risk METHOD ★ the ask path's
    #    level is a function of the tool name and the arguments, so a
    #    SECOND implementation has to have that signature to be
    #    callable the same way.  (The first draft looked for the
    #    fork-bomb literal instead -- measuring its hit set showed the
    #    eval harness's DESTRUCTIVE_PATTERNS list, which answers a
    #    different question, so that predicate was too wide.)
    base = root / PERMISSION_MAIN
    signatures = []
    if base.is_dir():
        for path in sorted(base.rglob("*.java")):
            try:
                text = strip_comments(path.read_text(encoding="utf-8",
                                                     errors="replace"))
            except OSError:
                continue
            for m in re.finditer(r"\bRisk\s+(\w+)\s*\(\s*String\s+\w+\s*,"
                                 r"\s*Map\b", text):
                signatures.append("%s#%s"
                                   % (path.relative_to(root).as_posix(),
                                      m.group(1)))
    expected = ["%s#level" % OWNER]
    if sorted(signatures) != expected:
        problems.append(
            "3. %d method(s) compute a risk level from (tool name, arguments) "
            "-- %s -- and exactly one may: the owner.  A second one is a "
            "SECOND answer to 'how risky is this call?', and the two copies "
            "drift." % (len(signatures), ", ".join(sorted(signatures)) or "none"))
    else:
        checked += 1

    # -- 4. ONE vocabulary ------------------------------------------------
    try:
        man = json.loads(manifest_raw)
    except ValueError as exc:
        return checked, problems + ["NOT MEASURED: the manifest does not "
                                    "parse: %s" % exc]
    cat = (man.get("categories") or {}).get(CATEGORY)
    if not isinstance(cat, dict) or not cat:
        return checked, problems + [
            "4. NOT MEASURED: the manifest has no usable '%s' category -- the "
            "vocabulary cannot be measured" % CATEGORY]

    manifest_levels = set(cat.values())

    enum_levels = java_enum_levels(enum_src)
    if enum_levels is None:
        return checked, problems + [
            "4. NOT MEASURED: the shared enum could not be read"]
    java_levels = set(w for _, w in enum_levels)
    java_names = set(n for n, _ in enum_levels)

    if java_levels != manifest_levels:
        problems.append(
            "4. the shared enum's levels %s are not the manifest's %s -- the "
            "daemon's own type must be able to name every level the product "
            "publishes (it could not name 'critical' before R470)"
            % (sorted(java_levels), sorted(manifest_levels)))
    elif java_names != set(cat.keys()):
        problems.append(
            "4. the shared enum's constants %s are not the manifest's keys %s "
            "-- the manifest maps constant -> wire value, and both sides of "
            "that mapping have to agree"
            % (sorted(java_names), sorted(cat.keys())))
    else:
        checked += 1

    for rel, src in ((DESKTOP_TYPES, desktop_src), (TUI_STATE, tui_src)):
        unions = ts_risk_unions(src)
        if not unions:
            problems.append("4. %s declares no `riskLevel` union -- the "
                            "renderer's level list cannot be compared with "
                            "the manifest's" % rel)
            continue
        extra = set()
        for lits in unions:
            extra |= (lits - manifest_levels)
        if extra:
            problems.append(
                "4. %s declares a risk level the manifest does not list "
                "(%s vs %s) -- the renderers and the daemon must speak the "
                "same vocabulary" % (rel, sorted(extra),
                                     sorted(manifest_levels)))
        elif not any(lits == manifest_levels for lits in unions):
            problems.append(
                "4. %s never declares the FULL level list -- the manifest's "
                "levels are %s, and no union in that file names all of them"
                % (rel, sorted(manifest_levels)))
        else:
            checked += 1

    # -- 5. no consent DECISION program in the permission module -------
    #  ★ THE SHAPE OF A DECISION PROGRAM ★ a method that RETURNS a
    #    `*Decision` type.  The hit set was measured before the rule was
    #    written: exactly ONE, `GrantDecision.fromWire` -- the wire
    #    decoder in the enum itself, which decodes, it does not decide.
    #    A predicate that fires on a legitimate carrier trains people to
    #    ignore it, so the decoder is the one named exception.
    decision_returns = []
    if base.is_dir():
        for path in sorted(base.rglob("*.java")):
            try:
                text = strip_comments(path.read_text(encoding="utf-8",
                                                     errors="replace"))
            except OSError:
                continue
            for m in re.finditer(r"\b([A-Z]\w*Decision)\s+(\w+)\s*\(", text):
                if m.group(1) == "GrantDecision" and m.group(2) == "fromWire":
                    continue
                decision_returns.append("%s#%s"
                                       % (path.relative_to(root).as_posix(),
                                          m.group(2)))
    if decision_returns:
        problems.append(
            "5. %d method(s) in the permission module RETURN a decision type "
            "-- %s -- the permission module computes a level (the owner's "
            "job) and EXPLAINS a call (the rule table's job); it does not "
            "DECIDE (the ask path's job).  A second decision program is a "
            "second answer to 'allow, deny, or ask?', and the two copies "
            "drift."
            % (len(decision_returns), ", ".join(sorted(decision_returns))))
    else:
        checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the prompter computes a level of its own",
     PROMPTER,
     "        String riskLevel = org.aethercode.permission.categorize.ToolRisk",
     "        String riskLevel = \"high\".equals(\"rm -rf\") ? \"critical\" : \"high\";"
     " org.aethercode.permission.categorize.ToolRisk",
     "computes"),
    ("2. the prompter publishes an untyped level",
     PROMPTER,
     ".level(tool.name(), input).wire();",
     ".level(tool.name(), input).name().toLowerCase();",
     "the level must be the TYPED one"),
    ("3. a second implementation appears in the permission module",
     "aethercode/aethercode-permission/src/main/java/org/aethercode/permission"
     "/categorize/RiskCategorizer.java",
     "public final class RiskCategorizer {",
     "public final class RiskCategorizer {\n"
     "    static Risk level(String toolName, Map<String, Object> input) {\n"
     "        return Risk.HIGH;\n    }",
     "SECOND answer"),
    ("4. the manifest drops a level",
     MANIFEST,
     '"CRITICAL": "critical"',
     '"CRITICAL_": "critical"',
     "not the manifest's"),
    ("5. the desktop declares a level the manifest does not",
     DESKTOP_TYPES,
     "riskLevel: 'low' | 'medium' | 'high' | 'critical';",
     "riskLevel: 'low' | 'medium' | 'high' | 'critical' | 'extreme';",
     "does not list"),
    ("6. the TUI declares a level the manifest does not",
     TUI_STATE,
     'riskLevel: "low" | "medium" | "high" | "critical";',
     'riskLevel: "low" | "medium" | "high" | "critical" | "extreme";',
     "does not list"),
    ("7. a consent DECISION program appears in the permission module",
     "aethercode/aethercode-permission/src/main/java/org/aethercode/permission"
     "/categorize/RiskCategorizer.java",
     "public final class RiskCategorizer {",
     "public final class RiskCategorizer {\n"
     "    static ConsentDecision decide(ToolCall call) {\n"
     "        return null;\n    }",
     "DECIDE"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    missed = []
    for label, rel, old, new, expect in REVERSE_MUTATIONS:
        path = root / rel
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
    print("OK: the risk level has one owner and one vocabulary.")
    return 0


sys.exit(main())
