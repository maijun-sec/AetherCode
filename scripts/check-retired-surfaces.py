#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE RETIRED SURFACES STAY RETIRED (R488)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

A surface the product no longer has is still in the tree, and it still looks
like the product has it.  Four shapes of that, all retired in R488:

  1. ``org.aethercode.sdk.PlanClassifier`` -- a real "does this plan need the
     user's approval?" classifier with ZERO production callers.  It was the
     Java TUI's companion; the Node TUI replaced that TUI, and the
     classifier was left behind.  Its javadoc had to carry a "NO PRODUCTION
     CALLER" sentence BECAUSE IT WAS THERE, and a gate had to keep that
     sentence true.  ==> The surface itself was the defect: a second,
     contradicting answer to "does this plan need approval?" next to the one
     the product actually uses.
  2. ``aethercode-tui/src/compact-rpc.ts`` -- a typed client for four
     ``compact/*`` RPCs, zero importers, and it read four keys
     (``layer`` / ``elapsedMs`` / ``failed`` / ``failureReason``) that the
     daemon never sends.  The live path calls ``compact/status`` directly.
  3. ``MemoryLifecycle.runPeriodicDecay()`` -- a public method whose name
     says "periodic" and whose body says "run one pass now" (R484 moved the
     periodic trigger to ``requestDecayPass``).  ==> Renamed to
     ``runDecayPassNow()``, with NO deprecated alias: an alias nobody calls
     is the same defect wearing a hat, and this module is internal (the SDK
     has no ``distributionManagement`` -- it is not published to Maven
     Central).
  4. ``aethercode/README.md`` carried a HAND-COPIED table of 24 slash
     commands -- ten of which the product has not had since the Java TUI was
     retired (``/plan``, ``/approve``, ``/reject``, ``/jobs``,
     ``/job-output``, ``/job-kill``, ``/search``, ``/fork``, ``/select``,
     ``/vim``), while the TUI's real registry holds a different set again.
     ==> The table was a second copy of the command registry, and it had
     already drifted.  ==> R488 retires the table and points at ``/help``
     (which is GENERATED from the registry -- R378's lesson, applied to the
     README).

WHY ONE TABLE OF RETIREMENTS AND NOT FOUR GATES
================================================

A retirement has to stay retired, and the cheap way to say that is one table
with one rule shape ("this token is not in this scope" / "this file is not
there").  Four one-off gates would be four places to forget to update.

THE RULES ARE SHAPES, NOT PATHS
================================

Where a retirement has a vocabulary (``NEEDS_APPROVAL`` /
``CompactRpcClient`` / ``runPeriodicDecay``), the rule catches that
VOCABULARY -- so the surface cannot come back under another name.  A path
rule alone would not say that.

AND A COMMENT THAT NAMES A DELETED FILE IS ITS OWN DEFECT
==========================================================

Deleting a file is half of a retirement.  The other half is that the tree
must stop POINTING AT IT: a comment that says "see
``aethercode-tui/src/compact-rpc.ts``" sends the next reader to a file
that is not there, and the reader has no way to know the file is gone --
they simply look longer.

That is why there are two kinds of rule here, and they treat comments
differently:

  * ``absent-token`` (a retired NAME) -- the Java scopes are scanned with
    their comments stripped, because a javadoc has to be able to NAME the
    old thing.  That is how a reader learns the rename.
  * ``absent-file-mention`` (a retired FILE PATH) -- the source scopes
    are scanned WITH their comments, because the whole defect is the
    pointer.  A name is fine in prose; a path is a place to go.

The scopes for the path rule are the SOURCE trees only (Java main and
test, the TUI's ``src`` and ``scripts``, the desktop renderer).  The
register under ``doc/tech-docs/`` is where a retirement is RECORDED, so it
has to be able to name the retired path; the design docs under ``docs/``
and the paper summaries under ``reference/`` are narrative.  A rule that
banned the path everywhere would force those to be reworded every round,
and a rule nobody can satisfy is a rule nobody runs.

WHY THE JAVA SCOPES ARE SCANNED WITHOUT THEIR COMMENTS
======================================================

A javadoc has to be able to NAME the old thing (that is how a reader learns
the rename), so the Java scopes are scanned with their comments stripped --
the same discipline the other gates use ("a comment that says it is not
there is not evidence that it is not there").  The TypeScript scope is NOT
stripped: no comment in that tree names the retired interface, and a name
that shows up even in a comment is a name on its way back.

THREE STATES, NOT TWO (house rule)
====================================

  ``0`` OK            -- every retirement holds.
  ``1`` BROKEN        -- a retired surface is back.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-retired-surfaces.py [--root <repo>]
    python -B scripts/check-retired-surfaces.py --reverse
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

# ---------------------------------------------------------------- the scopes
SCOPE_JAVA_MAIN = "java-main"
SCOPE_TUI_SRC = "tui-src"
SCOPE_MEMORY_MAIN = "memory-main"
SCOPE_SOURCE = "source"

README_REL = "aethercode/README.md"

# The source scopes: every tree where a reader would go looking for a
# file that a comment names.  Each entry is REQUIRED -- if one of them
# disappears the scope could not be read, and a rule that cannot be read
# is reported as NOT MEASURED (exit code 2), never as a pass.
SOURCE_REQUIRED_DIRS = (
    "aethercode-tui/src",
    "aethercode-tui/scripts",
    "aethercode-desktop/src",
)
SOURCE_TEXT_SUFFIXES = (".java", ".ts", ".tsx", ".mts", ".mjs", ".cjs",
                        ".js", ".json", ".html", ".css", ".md")
SOURCE_SKIP_DIRS = ("target", "node_modules", "dist", "build", "coverage",
                    ".git", ".next", "release", "pkg-old", "resources")


def _java_files(root):
    out = []
    for d in sorted(root.glob("aethercode/*/src/main/java")):
        if d.is_dir():
            out.extend(sorted(d.rglob("*.java")))
    return out


def _source_files(root):
    """Every text file in the source scopes, with build output pruned."""
    out = []
    java_dirs = [d for d in sorted(root.glob("aethercode/*/src")) if d.is_dir()]
    if not java_dirs:
        return None
    parts = list(java_dirs)
    for rel in SOURCE_REQUIRED_DIRS:
        p = root / rel
        if not p.is_dir():
            # ★ A required scope is MISSING: the rule would scan less and
            #   still call it green.  "NOT MEASURED" is the honest answer.
            return None
        parts.append(p)
    for base in parts:
        for p in sorted(base.rglob("*")):
            if not p.is_file():
                continue
            if p.suffix not in SOURCE_TEXT_SUFFIXES:
                continue
            parts_rel = p.relative_to(base).parts
            if any(seg in SOURCE_SKIP_DIRS or seg.startswith("tmp-")
                   for seg in parts_rel[:-1]):
                continue
            out.append(p)
    return out or None


def scope_files(root, scope):
    """The files a scope reads, or None when the scope cannot be found."""
    if scope == SCOPE_JAVA_MAIN:
        out = _java_files(root)
        return out or None
    if scope == SCOPE_TUI_SRC:
        d = root / "aethercode-tui" / "src"
        if not d.is_dir():
            return None
        out = [p for p in sorted(d.rglob("*"))
               if p.is_file() and p.suffix in (".ts", ".tsx", ".mts")]
        return out or None
    if scope == SCOPE_MEMORY_MAIN:
        d = root / "aethercode" / "aethercode-memory" / "src" / "main" / "java"
        if not d.is_dir():
            return None
        out = sorted(d.rglob("*.java"))
        return out or None
    if scope == README_REL:
        p = root / README_REL
        return [p] if p.is_file() else None
    if scope == SCOPE_SOURCE:
        return _source_files(root)
    return None


def scope_is_java(scope):
    return scope in (SCOPE_JAVA_MAIN, SCOPE_MEMORY_MAIN)


# ------------------------------------------------------- the comment stripper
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


# ------------------------------------------------------------ the retirements
# (id, round, kind, scope-or-path, needle, why)
#
#   kind "absent-file"   -> the path must not exist
#   kind "absent-token"  -> the needle must not appear in the scope
#   kind "absent-line"   -> no line of the scope may match the regex
#   kind "present-token" -> the needle must appear in the scope
RETIREMENTS = [
    ("sdk-plan-classifier",
     "R488", "absent-file",
     "aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/PlanClassifier.java",
     None,
     "the plan-approval classifier was the Java TUI's companion and had no "
     "production caller; the surface itself was the defect"),
    ("sdk-plan-verdict-vocabulary",
     "R488", "absent-token", SCOPE_JAVA_MAIN, "NEEDS_APPROVAL",
     "the verdict vocabulary is what the surface LOOKED like; a retirement "
     "that only deletes a file lets it come back under another name"),
    ("tui-compact-client",
     "R488", "absent-file", "aethercode-tui/src/compact-rpc.ts",
     None,
     "a typed client for four compact RPCs, zero importers, reading four keys "
     "the daemon never sends"),
    ("tui-compact-client-vocabulary",
     "R488", "absent-token", SCOPE_TUI_SRC, "CompactRpcClient",
     "the interface name is the shape a second implementation would take"),
    ("memory-run-periodic-decay",
     "R488", "absent-token", SCOPE_MEMORY_MAIN, "runPeriodicDecay",
     "the old public name promised 'periodic' while the body ran one pass "
     "now; the name was the lie"),
    ("memory-run-decay-pass-now",
     "R488", "present-token", SCOPE_MEMORY_MAIN, "runDecayPassNow",
     "THE REPLACEMENT MUST EXIST: a retirement that also deletes the "
     "replacement would leave the product with neither name"),
    ("readme-slash-table",
     "R488", "absent-line", README_REL, r"^\|\s*`/",
     "the README's hand-copied slash-command table was a second copy of the "
     "TUI's command registry, and ten of its rows had been fiction since the "
     "Java TUI was retired"),
    ("readme-points-at-help",
     "R488", "present-token", README_REL, "`/help`",
     "THE REPLACEMENT MUST EXIST: the table is retired, so the README has to "
     "point at the GENERATED list instead"),
    ("retired-plan-classifier-file",
     "R488", "absent-file-mention", SCOPE_SOURCE, "PlanClassifier.java",
     "the classifier's FILE PATH: a comment that names it sends the next "
     "reader to a file that is not there any more"),
    ("retired-plan-classifier-test-file",
     "R488", "absent-file-mention", SCOPE_SOURCE, "PlanClassifierTest.java",
     "the deleted test's FILE PATH, for the same reason"),
    ("retired-compact-client-file",
     "R488", "absent-file-mention", SCOPE_SOURCE, "compact-rpc.ts",
     "the TUI's deleted compact client's FILE PATH, for the same reason"),
    ("retired-compact-client-test-file",
     "R488", "absent-file-mention", SCOPE_SOURCE, "r194-compact-rpc.test.mjs",
     "the deleted test's FILE PATH, for the same reason"),
    ("retired-compact-e2e-test-file",
     "R488", "absent-file-mention", SCOPE_SOURCE, "r194-end-to-end.test.mjs",
     "the deleted end-to-end test's FILE PATH, for the same reason"),
]


def _text_of(p, strip):
    try:
        raw = p.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return None
    return strip_java_comments(raw) if strip else raw


# ---------------------------------------------------------------- the checks
def run_checks(root):
    problems = []
    checked = 0

    for rid, rnd, kind, scope, needle, why in RETIREMENTS:
        checked += 1

        if kind == "absent-file":
            p = root / scope
            if p.exists():
                problems.append(
                    "%s: the retired file is back: %s (%s) -- %s"
                    % (rid, scope, rnd, why))
            continue

        files = scope_files(root, scope)
        if files is None:
            problems.append(
                "%s: NOT MEASURED: the scope %s could not be read -- the rule "
                "would be vacuous" % (rid, scope))
            continue

        strip = scope_is_java(scope)

        if kind == "absent-token":
            hits = []
            for p in files:
                t = _text_of(p, strip)
                if t is None:
                    problems.append("%s: NOT MEASURED: cannot read %s" % (rid, p))
                    continue
                if needle in t:
                    hits.append(p.relative_to(root).as_posix())
            if hits:
                problems.append(
                    "%s: the retired vocabulary %r is back in %d file(s): %s "
                    "(%s) -- %s" % (rid, needle, len(hits),
                                    ", ".join(hits[:5]), rnd, why))
            continue

        if kind == "absent-file-mention":
            # ★ COMMENTS ARE INCLUDED ON PURPOSE ★ the whole defect is the
            #   pointer, and a pointer that lives in a comment is still a
            #   pointer.  (The retired NAME rules strip comments, because a
            #   javadoc must be able to name the old thing.)
            hits = []
            for p in files:
                t = _text_of(p, strip=False)
                if t is None:
                    problems.append("%s: NOT MEASURED: cannot read %s" % (rid, p))
                    continue
                if needle in t:
                    hits.append(p.relative_to(root).as_posix())
            if hits:
                problems.append(
                    "%s: the tree still POINTS AT the deleted file %r in %d "
                    "file(s): %s (%s) -- %s"
                    % (rid, needle, len(hits), ", ".join(hits[:5]), rnd, why))
            continue

        if kind == "present-token":
            found = False
            for p in files:
                t = _text_of(p, strip)
                if t is None:
                    problems.append("%s: NOT MEASURED: cannot read %s" % (rid, p))
                    continue
                if needle in t:
                    found = True
                    break
            if not found:
                problems.append(
                    "%s: the replacement %r is not there (%s) -- %s"
                    % (rid, needle, rnd, why))
            continue

        if kind == "absent-line":
            rx = re.compile(needle)
            hits = []
            for p in files:
                t = _text_of(p, strip)
                if t is None:
                    problems.append("%s: NOT MEASURED: cannot read %s" % (rid, p))
                    continue
                for i, ln in enumerate(t.splitlines(), 1):
                    if rx.search(ln):
                        hits.append("%s:%d" % (p.relative_to(root).as_posix(), i))
                        break
            if hits:
                problems.append(
                    "%s: the retired shape is back in %d file(s): %s (%s) -- %s"
                    % (rid, len(hits), ", ".join(hits[:5]), rnd, why))
            continue

        problems.append("%s: unknown rule kind %r" % (rid, kind))

    return checked, problems


# -------------------------------------------------------------- the self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts."""
    problems = []
    src = ('class A { /** a comment with NEEDS_APPROVAL inside */ '
           'int x = 1; String s = "a // b"; }')
    stripped = strip_java_comments(src)
    if "NEEDS_APPROVAL" in stripped:
        problems.append("the comment stripper does not remove a block comment")
    if "int x = 1" not in stripped:
        problems.append("the comment stripper eats the code")
    if '"a // b"' not in stripped:
        problems.append("the comment stripper eats a string literal")
    if not re.search(r"^\|\s*`/", "| `/help` |"):
        problems.append("the retired README row shape does not match its rule")
    return problems


# ------------------------------------------------------------------ reverse
# Each mutation must turn THIS gate red.  The tree is copied first, and the
# copy is never a git repository -- a reverse check that ran on a copy and
# asked git for its file list would scan NOTHING and pass for the wrong
# reason.
REVERSE_MUTATIONS = [
    ("1. the retired plan classifier comes back",
     "sdk-plan-classifier",
     "aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/PlanClassifier.java",
     "class PlanClassifier { enum Verdict { TRIVIAL, NEEDS_APPROVAL } }",
     "create"),
    ("2. the plan-approval vocabulary comes back under another name",
     "sdk-plan-verdict-vocabulary",
     "aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java",
     "NEEDS_APPROVAL",
     "append"),
    ("3. the TUI's compact client comes back",
     "tui-compact-client",
     "aethercode-tui/src/compact-rpc.ts",
     "export interface CompactRpcClient { run(): Promise<void>; }",
     "create"),
    ("4. the compact-client vocabulary comes back",
     "tui-compact-client-vocabulary",
     "aethercode-tui/src/state.ts",
     "CompactRpcClient",
     "append"),
    ("5. the old decay name comes back",
     "memory-run-periodic-decay",
     "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java",
     "runPeriodicDecay",
     "append"),
    ("6. the replacement decay name disappears",
     "memory-run-decay-pass-now",
     "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java",
     "runDecayPassNow",
     "remove"),
    ("7. the README grows a hand-copied slash-command table again",
     "readme-slash-table",
     README_REL,
     "| `/plan`       | Enter plan mode                                       |",
     "append"),
    ("8. the README stops pointing at the generated list",
     "readme-points-at-help",
     README_REL,
     "`/help`",
     "remove"),
    ("9. a source file points at the deleted plan classifier",
     "retired-plan-classifier-file",
     "aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java",
     "// see PlanClassifier.java",
     "append"),
    ("10. a test file points at the deleted plan classifier test",
     "retired-plan-classifier-test-file",
     "aethercode/aethercode-evals/src/test/java/org/aethercode/evals/sdk/plan/SdkPlanInterfaceTest.java",
     "// see PlanClassifierTest.java",
     "append"),
    ("11. a source file points at the deleted TUI compact client",
     "retired-compact-client-file",
     "aethercode-tui/src/state.ts",
     "// see aethercode-tui/src/compact-rpc.ts",
     "append"),
    ("12. a test file points at the deleted compact-client test",
     "retired-compact-client-test-file",
     "aethercode-tui/scripts/test/r96-memory-rpc.test.mjs",
     "// see r194-compact-rpc.test.mjs",
     "append"),
    ("13. a test file points at the deleted end-to-end test",
     "retired-compact-e2e-test-file",
     "aethercode-tui/scripts/test/shim-compile.mjs",
     "// see r194-end-to-end.test.mjs",
     "append"),
]


def _copy_tree(src, dst):
    if src.is_dir():
        shutil.copytree(src, dst, dirs_exist_ok=True,
                        ignore=shutil.ignore_patterns("target", "node_modules"))
    elif src.is_file():
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    missed = []
    with tempfile.TemporaryDirectory(prefix="retired-surfaces-rev-") as tmp:
        base = Path(tmp) / "tree"
        # The source scopes the path rules read: java main AND test, the
        # TUI's src and scripts, the desktop renderer.
        for d in sorted(root.glob("aethercode/*/src")):
            if d.is_dir():
                _copy_tree(d, base / d.relative_to(root))
        for rel in ("aethercode-tui/src", "aethercode-tui/scripts",
                    "aethercode-desktop/src", README_REL):
            src = root / rel
            if src.exists():
                _copy_tree(src, base / rel)

        for label, rid, rel, payload, how in REVERSE_MUTATIONS:
            path = base / rel
            if how == "create":
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(payload, encoding="utf-8")
            else:
                if not path.is_file():
                    print("  X SETUP BROKEN: %s -- the mutation anchor %s is not "
                          "in the copy" % (label, rel))
                    missed.append(label)
                    continue
                text = path.read_text(encoding="utf-8")
                if how == "remove":
                    # ★ EVERY OCCURRENCE ★ an anchor that appears twice and is
                    #   changed once leaves the other copy alive -- and the
                    #   replacement token may appear in a javadoc BEFORE it
                    #   appears in the code, so removing only the first one
                    #   leaves the code saying it.
                    if payload not in text:
                        print("  X SETUP BROKEN: %s -- the anchor %r is not in %s"
                              % (label, payload[:40], rel))
                        missed.append(label)
                        continue
                    path.write_text(text.replace(payload, "REMOVED"),
                                    encoding="utf-8")
                else:
                    # an APPEND mutation needs the FILE, not the payload: the
                    # payload is what it ADDS.
                    path.write_text(text + "\n" + payload + "\n", encoding="utf-8")

            _checked, problems = run_checks(base)
            hit = [p for p in problems if p.startswith(rid + ":")]
            if hit:
                print("  OK %-58s -> %s" % (label, hit[0][:100]))
            else:
                print("  X %-58s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)

            # restore
            if how == "create":
                if path.exists():
                    path.unlink()
            else:
                src = root / rel
                if src.is_file():
                    shutil.copyfile(src, path)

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
                    help="mutate a copy of the tree and assert each retirement "
                         "is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if not args.reverse:
        instrument = self_check()
        if instrument:
            for p in instrument:
                print("  X the measuring instrument is broken: %s" % p)
            print("BROKEN: the gate cannot measure, so it cannot pass")
            return 1
        print("=== the instrument agrees with hand-computed shapes ===")

    if args.reverse:
        return run_reverse(root)

    checked, problems = run_checks(root)
    if not checked:
        for p in problems:
            print("X %s" % p)
        return 2
    if problems:
        for p in problems:
            print("X %s" % p)
        print("BROKEN: %d problem(s) in %d retirement(s)" % (len(problems), checked))
        return 1
    print("OK: every retired surface stays retired (%d retirement(s))" % checked)
    return 0


if __name__ == "__main__":
    sys.exit(main())
