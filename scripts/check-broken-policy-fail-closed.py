#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""A BROKEN PERMISSION POLICY MUST NOT BECOME AN ALLOW (R494)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

The judgement used to treat two different things as the same thing:

  * "the policy had no position on this call" -- a legitimate answer; and
  * "the policy threw" -- a broken configuration, a policy that raises, a
    policy whose dependency is down.

Both fell through to the tool's own ``checkPermissions``.  Most tools' own
check ALLOWS (the default in ``Tools`` is allow; only the self-guarding
tools refuse), so a policy that was broken turned into an ALLOW.  The user
saw "the tool ran", not "the permission layer is broken".

THE RULING
==========

A broken policy CLOSES the mutating half of the product:

  * a call that can have side effects is REFUSED, with a reason the model
    can act on and the operator can fix;
  * a read-only call still falls through to the tool's own check -- that is
    a statement about the TOOL, not about the policy, and the product
    already draws that same line everywhere else (``resolveSmart`` trusts
    ``Tool.isReadOnly`` to auto-allow read-only tools);
  * the failure is said OUT LOUD, at ERROR, on every execution path.

WHAT THIS GATE MEASURES
========================

★ THE SHAPE, NOT THE WORDING ★ it measures:

  1. the mutating half is the half that gets closed, and the line is the
     tool's own ``isReadOnly`` declaration;
  2. the refusal happens BEFORE the tool's own check is asked -- asking it
     first would answer the very question this branch exists to refuse;
  3. the reason lives in ONE place (``BrokenPolicy.message``);
  4. all three execution paths report the failure through ONE call
     (``BrokenPolicy.report``) -- three copies of the wording is three
     copies to drift;
  5. the failure is logged at ERROR, not WARN.

★ THE MUTATION THAT MUST STAY GREEN ★ rewording the refusal must NOT turn
this gate red: a gate that punishes a reworded sentence trains its reader
to ignore it.

THREE STATES, NOT TWO (house rule)
===================================

  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-broken-policy-fail-closed.py [--root <repo>]
    python -B scripts/check-broken-policy-fail-closed.py --reverse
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
import sys
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

BROKEN_REL = ("aethercode/aethercode-core/src/main/java/"
              "org/aethercode/core/engine/BrokenPolicy.java")
GATE_REL = ("aethercode/aethercode-core/src/main/java/"
            "org/aethercode/core/engine/PermissionGate.java")
EXEC_REL = ("aethercode/aethercode-core/src/main/java/"
            "org/aethercode/core/engine/StreamingToolExecutor.java")
ADAPTER_REL = ("aethercode/aethercode-engine-springai/src/main/java/"
               "org/aethercode/engine/springai/ToolAdapter.java")

# the wording of the refusal, and the one place it may live
REASON_TAIL = "fix the permission configuration"
# the old per-path WARN lines: three copies of one fact is three copies to drift
OLD_WARNINGS = ("policy.check threw for", "permission check threw for")


def read(root, rel):
    p = root / rel
    if not p.is_file():
        return None
    try:
        return p.read_text(encoding="utf-8")
    except OSError:
        return None


# ---------------------------------------------------------------- the checks
def run_checks(root):
    problems = []
    checked = 0

    broken = read(root, BROKEN_REL)
    gate = read(root, GATE_REL)
    executor = read(root, EXEC_REL)
    adapter = read(root, ADAPTER_REL)

    for label, text, rel in (("broken", broken, BROKEN_REL),
                             ("gate", gate, GATE_REL),
                             ("executor", executor, EXEC_REL),
                             ("adapter", adapter, ADAPTER_REL)):
        if text is None:
            problems.append(
                "not-measured: %s could not be read (%s)" % (label, rel))
    if problems:
        return checked, problems

    # --- 1. the mutating half is the half that gets closed ---------------
    checked += 1
    if "isReadOnly(" not in broken:
        problems.append(
            "closes-the-mutating-half: %s does not mention isReadOnly -- the "
            "half that gets closed must be the half that can have side "
            "effects, and the tool's own declaration is where that line is "
            "drawn" % BROKEN_REL)
    if "BrokenPolicy.closes(" not in gate:
        problems.append(
            "closes-the-mutating-half: %s never asks BrokenPolicy.closes -- "
            "the judgement would not know which half to close" % GATE_REL)

    # --- 2. the refusal comes BEFORE the tool's own check ----------------
    checked += 1
    i_refuse = gate.find("Decision.deny(BrokenPolicy.message(")
    i_tool = gate.find("tool.checkPermissions(")
    if i_refuse < 0:
        problems.append(
            "refusal-precedes-the-tool-check: %s does not refuse with the "
            "broken-policy reason -- a broken policy must refuse, not ask the "
            "tool (whose own check mostly allows)" % GATE_REL)
    elif i_tool < 0:
        problems.append(
            "refusal-precedes-the-tool-check: %s no longer asks the tool's own "
            "check at all -- the read-only half still needs it" % GATE_REL)
    elif i_refuse > i_tool:
        problems.append(
            "refusal-precedes-the-tool-check: in %s the refusal comes AFTER "
            "the tool's own check -- by then the tool has already allowed the "
            "call, and the broken policy would be too late" % GATE_REL)

    # --- 3. the reason lives in one place --------------------------------
    checked += 1
    if "public static String message(" not in broken:
        problems.append(
            "one-reason: %s does not own the reason -- a refusal whose "
            "wording is written at the call site gets copied" % BROKEN_REL)
    if REASON_TAIL in gate:
        problems.append(
            "one-reason: %s spells out the refusal itself -- that is a second "
            "copy of the reason" % GATE_REL)
    if gate.count("BrokenPolicy.message(") != 1:
        problems.append(
            "one-reason: %s uses BrokenPolicy.message %d time(s); the reason "
            "is used once, by the judgement" % (GATE_REL,
                                                gate.count("BrokenPolicy.message(")))

    # --- 4. every path reports it the same way ---------------------------
    checked += 1
    n_exec = executor.count("BrokenPolicy.report(")
    if n_exec != 2:
        problems.append(
            "one-report: %s reports the failure %d time(s); the executor has "
            "TWO observation paths and both must say it" % (EXEC_REL, n_exec))
    n_adapter = adapter.count("BrokenPolicy.report(")
    if n_adapter != 1:
        problems.append(
            "one-report: %s reports the failure %d time(s); it is one path "
            "and it must say it" % (ADAPTER_REL, n_adapter))
    for label, text, rel in (("executor", executor, EXEC_REL),
                             ("adapter", adapter, ADAPTER_REL)):
        for old in OLD_WARNINGS:
            if old in text:
                problems.append(
                    "one-report: %s still carries its own %r -- that is a "
                    "second copy of the fact, and it is the copy that drifts"
                    % (rel, old))

    # --- 5. the failure is loud ------------------------------------------
    checked += 1
    if "log.error(" not in broken:
        problems.append(
            "the-failure-is-loud: %s does not log at ERROR -- a broken "
            "permission layer that only warns is a broken permission layer "
            "nobody sees" % BROKEN_REL)
    if "log.warn(" in broken:
        problems.append(
            "the-failure-is-loud: %s still logs the failure at WARN" % BROKEN_REL)

    return checked, problems


# -------------------------------------------------------------- the self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts."""
    problems = []
    if "BrokenPolicy.closes(" not in "x BrokenPolicy.closes(tool, input) y":
        problems.append("the gauge cannot see a planted closes() call")
    if "Decision.deny(BrokenPolicy.message(" not in \
            "return Decision.deny(BrokenPolicy.message(t, e), e);":
        problems.append("the gauge cannot see a planted refusal")
    if "isReadOnly(" not in "return tool != null && !tool.isReadOnly(input);":
        problems.append("the gauge cannot see a planted read-only line")
    return problems


# ------------------------------------------------------------------ reverse
# (label, the rule it must trip, the file, the payload, how, expect)
REVERSE_MUTATIONS = [
    ("1. the mutating half stops being the half that is closed",
     "closes-the-mutating-half", BROKEN_REL,
     "!tool.isReadOnly(input)", "replace", "true", "red"),
    ("2. the gate stops asking which half to close",
     "closes-the-mutating-half", GATE_REL,
     "BrokenPolicy.closes(tool, input)", "replace", "false", "red"),
    ("3. the broken policy stops refusing",
     "refusal-precedes-the-tool-check", GATE_REL,
     "Decision.deny(BrokenPolicy.message(", "replace",
     "Decision.allow(BrokenPolicy.message(", "red"),
    ("4. the reason gets a second copy in the judgement",
     "one-reason", GATE_REL,
     "        return Decision.deny(", "append",
     "        // \"fix the permission configuration\"", "red"),
    ("5. one execution path stops reporting the failure",
     "one-report", EXEC_REL,
     "BrokenPolicy.report(decision, call.name(), LOG);", "remove", "", "red"),
    ("6. a path grows its own copy of the wording",
     "one-report", ADAPTER_REL,
     "                BrokenPolicy.report(decision, name, LOG);", "append",
     "                LOG.warn(\"permission check threw for {}: {}\", name,"
     " decision.policyError().toString());", "red"),
    ("7. the failure stops being loud",
     "the-failure-is-loud", BROKEN_REL,
     "log.error(reportLine(decision, toolName), decision.policyError());", "replace",
     "log.warn(reportLine(decision, toolName), decision.policyError());", "red"),
    ("8. the refusal is reworded (MUST STAY GREEN)",
     "reword", BROKEN_REL,
     "fix the permission configuration", "replace",
     "repair the permission configuration", "green"),
]


def _mutate(text, payload, how, replacement):
    if how == "replace":
        if payload not in text:
            return None
        return text.replace(payload, replacement, 1)
    if how == "remove":
        if payload not in text:
            return None
        return text.replace(payload, replacement, 1)
    if how == "append":
        if payload not in text:
            return None
        return text.replace(payload, payload + "\n" + replacement, 1)
    raise AssertionError("unknown mutation kind %r" % how)


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    missed = []
    for label, rid, rel, payload, how, replacement, expect in REVERSE_MUTATIONS:
        path = root / rel
        if not path.is_file():
            print("  X SETUP BROKEN: %s -- %s is not there" % (label, rel))
            missed.append(label)
            continue
        original = path.read_bytes()
        try:
            mutated = _mutate(original.decode("utf-8"), payload, how, replacement)
            if mutated is None:
                print("  X SETUP BROKEN: %s -- the anchor %r is not in %s"
                      % (label, payload[:50], rel))
                missed.append(label)
                continue
            # ★ BYTES, NOT TEXT ★ `Path.write_text` translates "\n" into
            #   "\r\n" on Windows, so restoring an LF file through it would
            #   rewrite that file's whole line endings -- the mutation would
            #   leave a change behind in the working tree.
            path.write_bytes(mutated.encode("utf-8"))
            _checked, problems = run_checks(root)
        finally:
            path.write_bytes(original)

        hit = [p for p in problems if p.startswith(rid + ":")]
        if expect == "green":
            if problems:
                print("  X %-56s -> turned RED (it must stay GREEN): %s"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-56s -> stayed GREEN (as it must)" % label)
            continue
        if hit:
            print("  OK %-56s -> %s" % (label, hit[0][:96]))
        else:
            print("  X %-56s -> NOT CAUGHT (the mutation survived)" % label)
            missed.append(label)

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
                    help="mutate the tree and assert each invariant is caught")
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
    for p in problems:
        print("  X " + p)
    print()
    print("=== %d invariant(s) checked ===" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: a broken permission policy closes the mutating half, and every "
          "path says so the same way.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
