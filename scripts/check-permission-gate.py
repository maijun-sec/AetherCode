#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE PERMISSION JUDGEMENT LIVES IN ONE PLACE (R489)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

"May this tool call proceed?" is ONE question, and the product used to answer
it in more than one place:

  * the engine's ``StreamingToolExecutor`` had one copy per observation path
    (the queue-based one and the sink-based one);
  * the spring-ai ``ToolAdapter`` had a third.

Two copies of one judgement are two answers to one question.  When one of
them is edited, the other does not change -- and **nothing goes red**: the
two execution paths simply judge differently, and the only symptom is a
tool call that was allowed on one path and refused on the other.

==> The judgement now lives in ``PermissionGate.evaluate`` -- a pure
    function of (policy, tool, input, context) -> a decision.  Every
    execution path asks it.

WHY THE SIDE EFFECTS ARE NOT IN THE GATE
========================================

Counting a denial, recording an audit entry and logging are the CALLER's
business: the engine's executor counts them, the adapter does not.  A shared
judgement that counted would force one path's counters onto the other --
so the gate must not touch the counters, and this gate says so.

WHY THE COMMENTS ARE STRIPPED BEFORE THE JAVA IS READ
=====================================================

A javadoc has to be able to NAME the old thing -- that is how a reader
learns what happened.  "The executor used to call ``tool.checkPermissions``"
is documentation, not a second implementation.  So the code is measured, not
the prose.

WHAT ELSE THIS GATE PINS
========================

★ THE PROXY SWITCH STAYS ON ★ ``SpringAiChatClient`` sets
``proxyToolCalls(true)``: spring-ai reports the model's tool-call request
instead of executing it, and the engine's executor owns the execution.  The
adapter is the SECOND path -- the one that runs if the switch is ever turned
off -- and it is gated by the same shared gate, so a flipped switch cannot
produce an ungated tool call.

THREE STATES, NOT TWO (house rule)
===================================

  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-permission-gate.py [--root <repo>]
    python -B scripts/check-permission-gate.py --reverse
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

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

GATE_REL = "aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/PermissionGate.java"
EXEC_REL = "aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/StreamingToolExecutor.java"
ADAPTER_REL = ("aethercode/aethercode-engine-springai/src/main/java/"
               "org/aethercode/engine/springai/ToolAdapter.java")
CLIENT_REL = ("aethercode/aethercode-engine-springai/src/main/java/"
              "org/aethercode/engine/springai/SpringAiChatClient.java")

# the two ways to ask, as they appear in the CODE
ASK_POLICY = "policy.check("
ASK_TOOL = "tool.checkPermissions("

# the things the shared judgement must NOT do -- they are the caller's job
SIDE_EFFECTS = ("incPermissionDeny", "incPermissionAutoApprove",
                "metricsCollector", "PermissionAuditLog")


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


def read_code(root, rel):
    """(the code without its comments, the raw text) -- or (None, None)."""
    p = root / rel
    if not p.is_file():
        return None, None
    try:
        raw = p.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return None, None
    return strip_java_comments(raw), raw


# ---------------------------------------------------------------- the checks
def run_checks(root):
    problems = []
    checked = 0

    gate_code, gate_raw = read_code(root, GATE_REL)
    exec_code, _ = read_code(root, EXEC_REL)
    adapter_code, _ = read_code(root, ADAPTER_REL)
    client_code, _ = read_code(root, CLIENT_REL)

    # --- 1. the gate exists and is readable ------------------------------
    checked += 1
    if gate_code is None:
        problems.append(
            "gate-exists: NOT MEASURED: %s could not be read -- the rules below "
            "would be vacuous" % GATE_REL)
        return checked, problems

    # --- 2. the gate asks the policy once and the tool once --------------
    checked += 1
    n_policy = gate_code.count(ASK_POLICY)
    n_tool = gate_code.count(ASK_TOOL)
    if n_policy != 1:
        problems.append(
            "gate-asks-once: the gate asks the policy %d time(s) -- the "
            "judgement is supposed to live in exactly one place, and the "
            "policy is asked once" % n_policy)
    if n_tool != 1:
        problems.append(
            "gate-asks-once: the gate asks the tool's own check %d time(s) -- "
            "it is asked once" % n_tool)

    # --- 3. the gate has no side effects ---------------------------------
    checked += 1
    for token in SIDE_EFFECTS:
        if token in gate_code:
            problems.append(
                "gate-has-no-side-effects: the shared judgement mentions %r -- "
                "counting and auditing belong to the CALLER, otherwise one "
                "path's counters land on another path" % token)

    # --- 4. the executor asks nobody -------------------------------------
    checked += 1
    for label, code, rel in (("executor", exec_code, EXEC_REL),
                              ("adapter", adapter_code, ADAPTER_REL)):
        if code is None:
            problems.append(
                "%s-asks-nobody: NOT MEASURED: %s could not be read" % (label, rel))
            continue
        if ASK_POLICY in code:
            problems.append(
                "%s-asks-nobody: %s asks the policy itself -- the judgement "
                "lives in PermissionGate, and a second copy drifts without "
                "anything going red" % (label, rel))
        if ASK_TOOL in code:
            problems.append(
                "%s-asks-nobody: %s asks the tool's own check itself -- the "
                "judgement lives in PermissionGate" % (label, rel))

    # --- 5. every execution path calls the gate --------------------------
    checked += 1
    n_exec = (exec_code or "").count("PermissionGate.evaluate(")
    if exec_code is not None and n_exec != 2:
        problems.append(
            "paths-call-the-gate: the executor calls the gate %d time(s); it "
            "has TWO observation paths (the queue-based one and the "
            "sink-based one) and both must ask the same gate" % n_exec)
    n_adapter = (adapter_code or "").count("PermissionGate.evaluate(")
    if adapter_code is not None and n_adapter != 1:
        problems.append(
            "paths-call-the-gate: the adapter calls the gate %d time(s); it "
            "is one path and it must ask the same gate" % n_adapter)

    # --- 6. the proxy switch stays ON -------------------------------------
    checked += 1
    if client_code is None:
        problems.append(
            "proxy-switch-stays-on: NOT MEASURED: %s could not be read" % CLIENT_REL)
    elif "proxyToolCalls(true)" not in client_code:
        problems.append(
            "proxy-switch-stays-on: %s no longer sets proxyToolCalls(true) -- "
            "spring-ai would execute the tool itself, outside the engine's "
            "event stream and transcript" % CLIENT_REL)

    return checked, problems


# -------------------------------------------------------------- the self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts."""
    problems = []
    # ★ THE STRING LITERAL MUST NOT CARRY THE NEEDLE ★ otherwise the
    #   instrument "sees" the needle in a literal and reports that the
    #   comment stripper failed -- a false alarm about the instrument.
    src = ('class A { /** a comment with policy.check( inside */ '
           'int x = 1; String s = "a // b"; }')
    stripped = strip_java_comments(src)
    if "policy.check(" in stripped:
        problems.append("the comment stripper does not remove a block comment")
    if "int x = 1" not in stripped:
        problems.append("the comment stripper eats the code")
    if '"a // b"' not in stripped:
        problems.append("the comment stripper eats a string literal")
    # ★ THE GAUGE MUST SEE A PLANTED CALL ★ a gauge that cannot see the
    #   defect it was written for is a gauge that always says OK.  The
    #   planted call has to be spelled the way the gauge looks for it.
    planted = ('class B { void f(PermissionPolicy policy, Tool t, Map m, Object c) { '
               'policy.check(t, m, c); } }')
    if ASK_POLICY not in strip_java_comments(planted):
        problems.append("the gauge cannot see a planted policy call")
    planted_tool = ('class C { void g(Tool tool, Map m, Object c) { '
                    'tool.checkPermissions(m, c); } }')
    if ASK_TOOL not in strip_java_comments(planted_tool):
        problems.append("the gauge cannot see a planted tool check")
    return problems


# ------------------------------------------------------------------ reverse
# (label, the rule it must trip, the file, the payload, how, expect)
#   expect "red"   -- the mutation must turn the gate RED
#   expect "green" -- the mutation must leave it GREEN (a rewording)
REVERSE_MUTATIONS = [
    ("1. the executor asks the policy itself again",
     "executor-asks-nobody", EXEC_REL,
     "                policy.check(tool, call.input(), ctx).get();\n", "append", "red"),
    ("2. the adapter asks the tool itself again",
     "adapter-asks-nobody", ADAPTER_REL,
     "                tool.checkPermissions(args, ctx).get();\n", "append", "red"),
    ("3. the gate stops asking the policy",
     "gate-asks-once", GATE_REL,
     "                pr = policy.check(tool, input, ctx).get();", "remove", "red"),
    ("4. the gate stops asking the tool",
     "gate-asks-once", GATE_REL,
     "                pr = tool.checkPermissions(input, ctx).get();", "remove", "red"),
    ("5. the shared judgement starts counting",
     "gate-has-no-side-effects", GATE_REL,
     "        metricsCollector.incPermissionDeny();", "append", "red"),
    ("6. one of the executor's two paths stops asking",
     "paths-call-the-gate", EXEC_REL,
     "                PermissionGate.evaluate(policy, tool, call.input(), ctx);",
     "remove-first", "red"),
    ("7. the adapter stops asking the gate",
     "paths-call-the-gate", ADAPTER_REL,
     "PermissionGate.evaluate(", "remove-first", "red"),
    ("8. the proxy switch is turned off",
     "proxy-switch-stays-on", CLIENT_REL,
     "proxyToolCalls(true)", "remove", "red"),
    ("9. a comment is reworded (MUST STAY GREEN)",
     "reword", EXEC_REL,
     "the engine's PermissionPolicy is now the source of truth",
     "reword", "green"),
]


def _mutate(text, payload, how):
    if how == "append":
        return text + "\n" + payload + "\n"
    if how == "remove":
        if payload not in text:
            return None
        return text.replace(payload, "REMOVED")
    if how == "remove-first":
        if payload not in text:
            return None
        return text.replace(payload, "REMOVED", 1)
    if how == "reword":
        if payload not in text:
            return None
        return text.replace(payload, "the engine's policy is now the source of truth", 1)
    raise AssertionError("unknown mutation kind %r" % how)


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    missed = []
    for label, rid, rel, payload, how, expect in REVERSE_MUTATIONS:
        path = root / rel
        if not path.is_file():
            print("  X SETUP BROKEN: %s -- %s is not there" % (label, rel))
            missed.append(label)
            continue
        original = path.read_text(encoding="utf-8")
        mutated = _mutate(original, payload, how)
        if mutated is None:
            print("  X SETUP BROKEN: %s -- the anchor %r is not in %s"
                  % (label, payload[:50], rel))
            missed.append(label)
            continue
        try:
            path.write_text(mutated, encoding="utf-8")
            _checked, problems = run_checks(root)
        finally:
            path.write_text(original, encoding="utf-8")

        hit = [p for p in problems if p.startswith(rid + ":")]
        if expect == "green":
            # ★ A MUTATION THAT MUST STAY GREEN ★ a reworded comment is not
            #   a defect; a harness that reported "NOT CAUGHT" for it would
            #   be training the reader to expect red for every change.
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
    print("OK: the permission judgement lives in one place, and every path asks it.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
