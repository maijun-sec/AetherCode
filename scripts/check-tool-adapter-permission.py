#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ EVERY TOOL-EXECUTION PATH IS GATED BY THE PERMISSION POLICY ★ (R483)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

The gap register's row 6 said the spring-ai ``ToolAdapter`` "bypasses
the permission check".  A re-read found the premise gone: the client
sets ``proxyToolCalls(true)``, so spring-ai reports the model's
tool-call request instead of executing it, and the engine's
``StreamingToolExecutor`` owns the execution (it asks the policy
first).

⇒ What was left was a real seam, in two halves:

  1. the adapter is the SECOND tool-execution path -- the one that
     runs if the proxy switch is ever turned off -- and it ran the
     tool with nobody's permission.  It also never consulted the
     tool's own ``checkPermissions``, so a tool that guards itself
     was not guarded on that path either;
  2. the adapter built its ``CallContext`` with a hard-coded session
     id, while the permission policy keys its skip-confirmation
     registry by ``ctx.sessionId()`` -- so the skip rounds would have
     been filed under a session that does not exist.

⇒ This gate measures the WIRING of both halves, plus the two
connections that carry the policy down to the adapter, plus the fact
that the engine's OWN execution path is still gated (so the two
paths cannot collapse into one ungated path).

INVARIANTS
==========

  1. the adapter asks the SHARED GATE before it runs the tool;
  2. the adapter does not ask the tool's own ``checkPermissions``
     itself (that question belongs to the gate);
  3. a DENY and an ASK both stop the call (the ASK fails closed --
     this path cannot put a question in front of the user);
  4. the spring-ai client hands the policy down to the adapter;
  5. the engine hands a LIVE policy (a supplier), not a snapshot --
     the engine swaps its policy when the mode changes, and a
     captured reference would keep judging by the old one;
  6. the adapter's ``CallContext`` carries the real session id, not a
     literal;
  7. the engine's own executor still asks the shared gate, and it asks
     it BEFORE it runs the tool (the live path stays gated);
  8. the gate sees something (no vacuous truth).

★ R489: THE SUBJECT OF RULES 1, 2 AND 7 MOVED ★ the judgement now lives
in ``PermissionGate``, so the QUESTIONS those rules ask are unchanged --
"is the call judged before the tool runs?" -- but the thing they look
for is the gate, not a policy call.  A rule that loses its subject has
to be re-anchored on the subject that replaced it; it does not get to
disappear with it.  (The gate's OWN shape -- it asks the policy once
and the tool once, and it counts nothing -- is measured by
``scripts/check-permission-gate.py``.)

★ WHY THE SOURCE ★ the Java module tests are not in the gate manifest,
so an invariant only they know about is an invariant the fast gates
cannot see.  ★ AND WHY THE COMMENTS ARE STRIPPED ★ a comment that says
"the adapter asks the policy" is not evidence that it does -- so the
gate reads the CODE, and the words stay the human's.

★ WHY THE ANCHORS ARE CALL EXPRESSIONS ★ a gate that asks "is the word
`policy.check` in the file?" would be answered by a comment or by a
dead local.  Every anchor below is a call expression, and the ORDER
between the check and the tool call is part of the judgement.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-tool-adapter-permission.py [--root <repo>]
    python -B scripts/check-tool-adapter-permission.py --reverse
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

ADAPTER_REL = ("aethercode/aethercode-engine-springai/src/main/java/org/"
               "aethercode/engine/springai/ToolAdapter.java")
CLIENT_REL = ("aethercode/aethercode-engine-springai/src/main/java/org/"
              "aethercode/engine/springai/SpringAiChatClient.java")
ENGINE_REL = ("aethercode/aethercode-sdk/src/main/java/org/"
              "aethercode/sdk/AetherCodeEngine.java")
EXECUTOR_REL = ("aethercode/aethercode-core/src/main/java/org/"
                "aethercode/core/engine/StreamingToolExecutor.java")

SOURCES = (ADAPTER_REL, CLIENT_REL, ENGINE_REL, EXECUTOR_REL)

# the adapter's callback: the method that actually runs a tool.
ADAPTER_CALL = "public String call(String toolInput)"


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


def call_arguments(text, call_index):
    """The text between the parentheses of a call that starts at
    ``call_index`` (the index of the opening parenthesis)."""
    if call_index < 0 or call_index >= len(text) or text[call_index] != "(":
        return ""
    depth = 0
    for k in range(call_index, len(text)):
        c = text[k]
        if c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return text[call_index + 1:k]
    return ""


def read_sources(root):
    """{relative posix path: code-without-comments}, or None when a file is
    missing."""
    out = {}
    for rel in SOURCES:
        p = root / rel
        if not p.is_file():
            return None
        try:
            out[rel] = strip_java_comments(p.read_text(encoding="utf-8"))
        except OSError:
            return None
    return out


# ------------------------------------------------------------------ checks
def run_checks(root):
    problems = []
    checked = 0

    src = read_sources(root)
    if src is None:
        return 0, ["NOT MEASURED: cannot read the tool adapter's sources"]

    adapter = src[ADAPTER_REL]
    client = src[CLIENT_REL]
    engine = src[ENGINE_REL]
    executor = src[EXECUTOR_REL]

    body = method_body(adapter, ADAPTER_CALL)

    # ---- I1: the SHARED GATE is asked BEFORE the tool runs --------------
    checked += 1
    if not body:
        problems.append(
            "1. NOT MEASURED: the adapter's call(String) could not be located -- "
            "the judgement would be vacuous")
    else:
        i_policy = body.find("PermissionGate.evaluate(")
        i_call = body.find("tool.call(")
        if i_call < 0:
            problems.append(
                "1. NOT MEASURED: the adapter no longer runs the tool at all -- "
                "the anchor is wrong")
        elif i_policy < 0:
            problems.append(
                "1. the adapter runs the tool without asking the shared "
                "permission gate -- the second tool-execution path is ungated")
        elif i_policy > i_call:
            problems.append(
                "1. the adapter runs the tool BEFORE it asks the shared "
                "permission gate -- the order is what makes the gate a gate")

    # ---- I2: the tool's own check is asked by the GATE, not here --------
    checked += 1
    if body and "tool.checkPermissions(" in body:
        problems.append(
            "2. the adapter asks the tool's own checkPermissions itself -- a "
            "tool that guards itself is guarded by the shared gate, and a "
            "second copy of that judgement drifts without anything going red")

    # ---- I3: a DENY and an ASK both stop the call -----------------------
    checked += 1
    if body:
        i_call = body.find("tool.call(")
        for label, needle in (("DENY", "PermissionGate.Kind.DENY"),
                              ("ASK", "PermissionGate.Kind.ASK")):
            i = body.find(needle)
            if i < 0:
                problems.append(
                    "3. the adapter does not handle a %s -- an unhandled verdict "
                    "would fall through to the tool" % label)
                continue
            if i_call >= 0 and i > i_call:
                problems.append(
                    "3. the adapter handles a %s AFTER the tool ran -- the "
                    "refusal would be too late" % label)
                continue
            j = body.find("return", i)
            if j < 0 or (i_call >= 0 and j > i_call):
                problems.append(
                    "3. the adapter handles a %s but does not return -- the "
                    "call would go on to run the tool" % label)

    # ---- I4: the client hands the policy down --------------------------
    checked += 1
    i = client.find("ToolAdapter.adapt(")
    if i < 0:
        problems.append(
            "4. NOT MEASURED: the spring-ai client does not build an adapter "
            "-- the judgement would be vacuous")
    else:
        args = call_arguments(client, client.find("(", i))
        if "policySupplier" not in args:
            problems.append(
                "4. the spring-ai client builds the adapter WITHOUT the policy "
                "-- the adapter would have nothing to ask")

    # ---- I5: the engine hands a LIVE policy, at EVERY wiring site ------
    checked += 1
    sites = [m.start() for m in re.finditer(r"sac\.appState\(", engine)]
    wirings = [m.start() for m in re.finditer(r"sac\.policySupplier\(", engine)]
    if not sites:
        problems.append(
            "5. NOT MEASURED: the engine never prepares a spring-ai client -- "
            "the judgement would be vacuous")
    else:
        if len(wirings) != len(sites):
            problems.append(
                "5. the engine prepares the spring-ai client %d time(s) but "
                "hands it the policy %d time(s) -- a client that arrives "
                "later (a provider switch) would carry no policy at all"
                % (len(sites), len(wirings)))
        for n, s in enumerate(sites):
            # the wiring belongs to the SAME block: the window stops at the
            # next site, so a later site cannot lend this one its wiring
            end = sites[n + 1] if n + 1 < len(sites) else len(engine)
            if "sac.policySupplier(" not in engine[s:end]:
                problems.append(
                    "5. the engine prepares a spring-ai client without handing "
                    "it the policy (site %d)" % (n + 1))
        for n, w in enumerate(wirings):
            args = call_arguments(engine, engine.find("(", w))
            if "() ->" not in args:
                problems.append(
                    "5. the engine hands the spring-ai client a policy SNAPSHOT, "
                    "not a supplier (site %d) -- a mode change would keep being "
                    "judged by the policy that was current at wiring time"
                    % (n + 1))
            elif "this.policy" not in args:
                problems.append(
                    "5. the engine's supplier does not read the engine's live "
                    "policy (site %d) -- the adapter would judge by something "
                    "else" % (n + 1))

    # ---- I6: the CallContext carries the REAL session id ---------------
    checked += 1
    if body:
        if "appState.sessionId()" not in body:
            problems.append(
                "6. the adapter never reads the app state's session id -- the "
                "permission policy keys its skip registry by ctx.sessionId()")
        i = body.find("new Tool.CallContext(")
        if i < 0:
            problems.append(
                "6. NOT MEASURED: the adapter builds no CallContext -- the "
                "judgement would be vacuous")
        else:
            args = call_arguments(body, body.find("(", i))
            first = args.split(",")[0].strip()
            if first.startswith('"'):
                problems.append(
                    "6. the adapter builds its CallContext with a HARD-CODED "
                    "session id -- the skip rounds would be filed under a "
                    "session that does not exist")

    # ---- I7: the engine's own path is still gated ----------------------
    checked += 1
    i_gate = executor.find("PermissionGate.evaluate(")
    if i_gate < 0:
        problems.append(
            "7. the engine's own executor no longer asks the shared permission "
            "gate -- the live tool-execution path would be ungated")
    else:
        i_tool = executor.find("tool.call(")
        if i_tool >= 0 and i_gate > i_tool:
            problems.append(
                "7. the engine's own executor runs the tool BEFORE it asks the "
                "shared permission gate -- the order is what makes the gate a gate")

    # ---- I8: the gate sees something -----------------------------------
    checked += 1
    for rel, code in src.items():
        if len(code.strip()) < 200:
            problems.append("%s looks empty -- the search scope is wrong" % rel)

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the adapter stops asking the shared gate",
     ADAPTER_REL,
     "                PermissionGate.Decision decision = PermissionGate.evaluate(\n",
     "                PermissionGate.Decision decision = null;\n"),
    ("2. the adapter asks the tool's own check itself",
     ADAPTER_REL,
     "                PermissionGate.Decision decision = PermissionGate.evaluate(\n",
     "                tool.checkPermissions(args, ctx).get();\n"
     "                PermissionGate.Decision decision = PermissionGate.evaluate(\n"),
    ("3. an ASK no longer stops the call",
     ADAPTER_REL,
     '                    return "ERROR: permission required: " + decision.message();\n',
     '                    LOG.warn("ask: {}", decision.message());\n'),
    ("4. the client stops handing the policy down",
     CLIENT_REL,
     "                callbacks.add(ToolAdapter.adapt(t, this.appState, this, this.subagentEngine,\n"
     "                        this.policySupplier));\n",
     "                callbacks.add(ToolAdapter.adapt(t, this.appState, this, this.subagentEngine));\n"),
    ("5. the engine hands a snapshot instead of a live policy",
     ENGINE_REL,
     "            sac.subagentEngine(this);\n"
     "            // ★ R483: the spring-ai adapter is the SECOND tool-execution\n"
     "            // path (today the proxy switch keeps it out of the live path,\n"
     "            // and the engine's executor owns the execution). Hand it the\n"
     "            // LIVE policy -- a supplier reads the engine's current policy\n"
     "            // at call time, so a permission-mode change is observed\n"
     "            // WITHOUT a third push site (the engine already pushes to the\n"
     "            // executor at two of them).\n"
     "            sac.policySupplier(() -> this.policy);\n",
     "            sac.subagentEngine(this);\n"
     "            // ★ R483: the spring-ai adapter is the SECOND tool-execution\n"
     "            // path (today the proxy switch keeps it out of the live path,\n"
     "            // and the engine's executor owns the execution). Hand it the\n"
     "            // LIVE policy -- a supplier reads the engine's current policy\n"
     "            // at call time, so a permission-mode change is observed\n"
     "            // WITHOUT a third push site (the engine already pushes to the\n"
     "            // executor at two of them).\n"
     "            sac.policySupplier(null);\n"),
    ("6. the adapter hard-codes the session id again",
     ADAPTER_REL,
     '                String sessionId = appState == null ? "spring-ai" : appState.sessionId();\n'
     "                Tool.CallContext ctx = new Tool.CallContext(sessionId, null, extras);\n",
     '                Tool.CallContext ctx = new Tool.CallContext("spring-ai", null, extras);\n'),
    ("7. the engine's own executor stops asking the shared gate",
     EXECUTOR_REL,
     "        PermissionGate.Decision decision =\n"
     "                PermissionGate.evaluate(policy, tool, call.input(), ctx);\n",
     "        PermissionGate.Decision decision = null;\n"),
    ("8. a client that arrives later carries no policy",
     ENGINE_REL,
     "            sac.appState(this.appState);\n"
     "            // ★ R483: a swapped-in client needs the LIVE policy too ★ the\n"
     "            // constructor wires it, and a client that arrives later (a\n"
     "            // provider switch) would otherwise carry no policy at all --\n"
     "            // which is the same class of bug as the executor's stale\n"
     "            // snapshot: the wiring is per-CLIENT, not per-ENGINE.\n"
     "            sac.policySupplier(() -> this.policy);\n",
     "            sac.appState(this.appState);\n"
     "            // ★ R483: a swapped-in client needs the LIVE policy too ★ the\n"
     "            // constructor wires it, and a client that arrives later (a\n"
     "            // provider switch) would otherwise carry no policy at all --\n"
     "            // which is the same class of bug as the executor's stale\n"
     "            // snapshot: the wiring is per-CLIENT, not per-ENGINE.\n"),
    ("9. the refusal wording changes (MUST STAY GREEN)",
     ADAPTER_REL,
     '                    return "ERROR: permission denied: " + decision.message();\n',
     '                    return "ERROR: the permission policy refused this call: " + decision.message();\n'),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="tool-adapter-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in SOURCES:
            src = root / rel
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(src, dst)

        for label, rel, old, new in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in "
                      "the file" % label)
                missed.append(label)
                continue
            # ★ EVERY occurrence is mutated ★ an anchor that appears twice
            # and is changed once leaves the other copy alive, and the
            # mutation then survives for the wrong reason.
            path.write_text(text.replace(old, new), encoding="utf-8")
            _checked, problems = run_checks(base)
            must_stay_green = "MUST STAY GREEN" in label
            if must_stay_green:
                if problems:
                    print("  X %-52s -> turned RED (it must stay GREEN): %s"
                          % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-52s -> stayed GREEN (as it must)" % label)
            elif problems:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            else:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            path.write_text(text, encoding="utf-8")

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
                    help="mutate a copy of the tree and assert each invariant "
                         "is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT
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
        print("BROKEN: %d problem(s) in %d invariant(s)" % (len(problems), checked))
        return 1
    print("OK: every tool-execution path is gated by the permission policy "
          "(%d invariant(s))" % checked)
    return 0


if __name__ == "__main__":
    sys.exit(main())
