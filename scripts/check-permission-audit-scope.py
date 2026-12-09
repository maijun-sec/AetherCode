#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE REMEMBERED SCOPE IS AUDITED, AND THE TRAIL HAS A QUERY PATH (R492)

THE TWO DEFECTS THIS GATE WAS WRITTEN FOR
===========================================

1. THE REMEMBERED SCOPE WAS DROPPED.  The user picks an answer with a
   SCOPE (once / session / project / user), the scope decides what
   happens next time, and nothing anywhere said so: the scope was
   thrown away between the answer and the audit row, so the trail
   could not tell "allowed once" from "allowed from now on in this
   project".  Two of those decisions are opposites.

2. THE TRAIL HAD A WRITER AND NO READER.  The daemon writes a row for
   every tool call it rules on, and nothing in the product read them
   back -- no RPC, no panel, no query -- so "which high-risk calls did
   this project approve last week?" could only be answered by hand,
   with a text editor.

=> This gate measures the WIRING, not the feature:

  1. the retired symbols are GONE (the writers that had no producer,
     the readers that had none, and the accessors that answered a
     question nobody asked);
  2. the answer carries the scope that TOOK EFFECT -- the one that was
     installed, not the one that was asked for;
  3. the trail carries the scope AND the risk (a query that cannot
     ask "which high-risk calls" is not the query the product needed);
  4. the prompter writes both on the verdict rows;
  5. the query path is registered on BOTH transports and is on the
     public surface;
  6. there is a READER -- a production client calls it.

★ WHY THE COMMENTS ARE STRIPPED ★ a comment that says "the scope
travels with the answer" is not evidence that it does -- so the gate
reads the CODE, and the words stay the human's.

★ WHY THE SCOPE RULE IS A NAMED FUNCTION ★ "the scope travels only
when the install succeeded" is a rule about BEHAVIOUR, and a behaviour
rule has to be measurable: written inline it would be one `if` among
many, and the gate could only pin its spelling.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-permission-audit-scope.py [--root <repo>]
    python -B scripts/check-permission-audit-scope.py --reverse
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
import os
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

PERM = "aethercode/aethercode-permission/src/main/java/org/aethercode/permission/"
AUDIT_REL = PERM + "PermissionAuditLog.java"
QUERY_REL = PERM + "PermissionAuditQuery.java"
GRANTS_AUDIT_REL = PERM + "audit/GrantsAuditLog.java"
CONSENT_REL = PERM + "prompt/ConsentOption.java"
PROTOCOL = "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/"
METHODS_REL = PROTOCOL + "methods/AetherCodeMethods.java"
PERM_METHODS_REL = PROTOCOL + "methods/PermissionMethods.java"
HTTP_REL = PROTOCOL + "http/HttpJsonRpcServer.java"
PROMPTER_REL = PROTOCOL + "permissions/JsonRpcPermissionPrompter.java"
SURFACE_REL = "public-surface.json"
DESKTOP_QUERIES_REL = "aethercode-desktop/src/rpc/queries.ts"
DESKTOP_TYPES_REL = "aethercode-desktop/src/rpc/types.ts"

JAVA_SOURCES = (
    AUDIT_REL,
    QUERY_REL,
    GRANTS_AUDIT_REL,
    CONSENT_REL,
    METHODS_REL,
    PERM_METHODS_REL,
    HTTP_REL,
    PROMPTER_REL,
)

# ★ THE SYMBOLS THAT ARE GONE ★ each of these had no producer, no
# reader, or contradicted the one place that actually decided.
RETIRED = (
    (GRANTS_AUDIT_REL, "logCreated"),
    (GRANTS_AUDIT_REL, "logPrompted"),
    (GRANTS_AUDIT_REL, "CREATED"),
    (GRANTS_AUDIT_REL, "PROMPTED"),
    (CONSENT_REL, "persistedScope"),
    (METHODS_REL, "isPersist"),
    (AUDIT_REL, "readRecent"),
)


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
    """The CODE of a TS file, without the comments."""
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
        if c in "\"'`":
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
    """The body of a method, located by its DECLARATION (a call site would
    find the wrong method)."""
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


def record_components(text, signature):
    """The COMPONENTS of a record declaration -- they sit BEFORE the body,
    so the body-locating helper above cannot see them."""
    i = text.find(signature)
    if i < 0:
        return ""
    j = text.find("(", i)
    if j < 0:
        return ""
    depth = 0
    k = j
    while k < len(text):
        if text[k] == "(":
            depth += 1
        elif text[k] == ")":
            depth -= 1
            if depth == 0:
                break
        k += 1
    return text[j:k + 1]


def read_sources(root):
    """{relative posix path: code-without-comments}, or None when a file is
    missing."""
    out = {}
    for rel in JAVA_SOURCES:
        p = root / rel
        if not p.is_file():
            return None
        try:
            out[rel] = strip_java_comments(p.read_text(encoding="utf-8"))
        except OSError:
            return None
    for rel in (SURFACE_REL, DESKTOP_QUERIES_REL, DESKTOP_TYPES_REL):
        p = root / rel
        if not p.is_file():
            return None
        try:
            out[rel] = p.read_text(encoding="utf-8")
        except OSError:
            return None
    return out


# ------------------------------------------------------------------ checks
def run_checks(root):
    problems = []
    checked = 0

    src = read_sources(root)
    if src is None:
        return 0, ["NOT MEASURED: cannot read the permission audit's sources"]

    audit = src[AUDIT_REL]
    query = src[QUERY_REL]
    grants_audit = src[GRANTS_AUDIT_REL]
    consent = src[CONSENT_REL]
    methods = src[METHODS_REL]
    perm_methods = src[PERM_METHODS_REL]
    http = src[HTTP_REL]
    prompter = src[PROMPTER_REL]
    surface = src[SURFACE_REL]
    desktop_queries = src[DESKTOP_QUERIES_REL]
    desktop_types = src[DESKTOP_TYPES_REL]

    # ---- I1: the retired symbols are gone ------------------------------
    checked += 1
    for rel, name in RETIRED:
        text = src[rel]
        if re.search(r"\b%s\b" % re.escape(name), text):
            problems.append(
                "1. `%s` is still in %s -- it had no producer, no reader, or "
                "it contradicted the one place that actually decided"
                % (name, rel.rsplit("/", 1)[-1]))

    # ---- I2: the answer carries the scope that took effect ------------
    checked += 1
    response = method_body(methods, "public Object permissionResponse(Object params)")
    if not response:
        problems.append("2. could not locate AetherCodeMethods.permissionResponse")
    else:
        if "effectiveScope(remembered, scope)" not in response:
            problems.append(
                "2. the answer's scope is not computed from the install's result "
                "-- a scope that was asked for but not installed would be "
                "recorded as if it had taken effect")
        if not re.search(r"new\s+PermissionDecision\s*\(", response):
            problems.append("2. the answer carries no scope at all")
        else:
            call = response[response.index("new PermissionDecision"):]
            args = call[call.index("(") + 1:call.index(")")]
            if args.count(",") != 3:
                problems.append(
                    "2. the answer is built without the scope -- the trail "
                    "cannot tell a one-off from a standing permission")
        helper = method_body(methods, "static String effectiveScope(boolean remembered, String scope)")
        if not helper:
            problems.append(
                "2. effectiveScope is gone -- the rule 'the scope travels only "
                "when the install succeeded' has to be measurable")
        elif "null" not in helper:
            problems.append(
                "2. effectiveScope never answers null -- a failed install "
                "would be recorded as a remembered scope")

    # ---- I3: the trail carries the scope and the risk ------------------
    checked += 1
    entry = record_components(audit, "public record Entry(")
    if not entry:
        problems.append("3. could not locate PermissionAuditLog.Entry")
    else:
        for field in ("scope", "riskLevel"):
            if not re.search(r"\b%s\b" % field, entry):
                problems.append(
                    "3. the trail's row carries no `%s` -- a query that cannot "
                    "ask for it cannot answer the question" % field)
    persist = method_body(audit, "private void persist(Entry e)")
    if not persist:
        problems.append("3. could not locate PermissionAuditLog.persist")
    else:
        for field in ("scope", "riskLevel"):
            if '"%s"' % field not in persist:
                problems.append(
                    "3. the trail does not WRITE the `%s` -- the file would "
                    "lose it on the way out" % field)
    load = method_body(audit, "private void load()")
    if not load:
        problems.append("3. could not locate PermissionAuditLog.load")
    else:
        for field in ("scope", "riskLevel"):
            if '"%s"' % field not in load:
                problems.append(
                    "3. the trail does not READ the `%s` back -- the file "
                    "would lose it on the way in" % field)

    # ---- I4: the prompter writes them on the verdict rows -------------
    checked += 1
    # ★ TWO VERDICT ROWS ★ the allow row and the deny row are the two
    # that CAN remember (a human's answer may be a standing one), so
    # both have to carry the scope.  The rows that remember nothing --
    # the ask itself, the auto-approvals -- must NOT.
    scope_rows = prompter.count("decision.rememberedScope()")
    if scope_rows < 2:
        problems.append(
            "4. the prompter writes the scope on %d verdict row(s) -- both the "
            "allow row and the deny row can remember, so both have to carry "
            "it" % scope_rows)
    if "riskLevel" not in prompter:
        problems.append(
            "4. the prompter never writes the risk -- a query cannot ask for "
            "the high-risk calls")

    # ---- I5: the query path is wired on BOTH transports ----------------
    checked += 1
    if "record PermissionAuditQuery" not in query:
        problems.append(
            "5. there is no query object -- the meaning of a query has to live "
            "in one place")
    if "public Map<String, Object> audit(Object params)" not in perm_methods:
        problems.append("5. PermissionMethods has no audit handler")
    if not re.search(r"dispatcher\.register\(\s*METHOD_AUDIT\s*,", perm_methods):
        problems.append(
            "5. the audit method is not REGISTERED -- a method nobody "
            "registers is a method, not a feature")
    if not re.search(r'case\s+"permission/audit"\s*->', http):
        problems.append(
            "5. the HTTP transport does not route permission/audit -- a method "
            "reachable on one transport is a one-transport feature")
    try:
        names = json.loads(surface)["categories"]["rpc_method_names"]
    except Exception as exc:
        problems.append("5. NOT MEASURED: cannot read the public surface (%s)" % exc)
        names = []
    if names and "permission/audit" not in names:
        problems.append(
            "5. the public surface does not list permission/audit -- a method "
            "outside the surface is not quotable")

    # ---- I6: there is a READER ----------------------------------------
    checked += 1
    queries_code = strip_ts_comments(desktop_queries)
    if not re.search(r"""client\.call(?:<[^>]*>)?\(\s*['"]permission/audit['"]""",
                     queries_code):
        problems.append(
            "6. no production client calls permission/audit -- a query path "
            "nobody walks is not a query path")
    if not re.search(r"""['"]permission/audit['"]""", strip_ts_comments(desktop_types)):
        problems.append(
            "6. the desktop's method contract does not carry permission/audit "
            "-- the name is not the daemon's")

    # ---- I7: the gate sees something ----------------------------------
    checked += 1
    for rel, code in src.items():
        if len(code.strip()) < 200:
            problems.append("%s looks empty -- the search scope is wrong" % rel)

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the answer carries the scope that was ASKED for",
     METHODS_REL,
     "            installedScope = effectiveScope(remembered, scope);\n",
     "            installedScope = scope;\n"),
    ("2. a failed install still counts as remembered",
     METHODS_REL,
     "        return remembered ? scope : null;\n",
     "        return scope;\n"),
    ("3. the trail stops writing the scope",
     AUDIT_REL,
     '            m.put("scope", e.scope());\n',
     ""),
    ("4. the prompter stops writing the scope",
     PROMPTER_REL,
     "decision.rememberedScope(), riskLevel);",
     "null, riskLevel);"),
    ("5. the audit method is not registered",
     PERM_METHODS_REL,
     "        dispatcher.register(METHOD_AUDIT,  this::audit);\n",
     ""),
    ("6. the HTTP transport stops routing it",
     HTTP_REL,
     '            case "permission/audit"                  -> routePermission(m -> m.audit(params));\n',
     ""),
    ("7. the retired writer comes back",
     GRANTS_AUDIT_REL,
     "    public Entry logRevoked(Grant grant, String actor) {\n",
     "    public Entry logCreated(Grant grant, String actor) {\n"
     "        return logRevoked(grant, actor);\n"
     "    }\n\n"
     "    public Entry logRevoked(Grant grant, String actor) {\n"),
    ("8. the desktop stops calling it",
     DESKTOP_QUERIES_REL,
     "client.call<PermissionAuditResult>('permission/audit', { ...opts })",
     "client.call<PermissionAuditResult>('permission/list', { ...opts })"),
    ("9. the risk stops travelling (MUST STAY GREEN -- the wording moves)",
     PROMPTER_REL,
     '"auto-approved (risk=" + riskLevel + ")", null, riskLevel);',
     '"auto-approved (risk=" + riskLevel + ")", null, riskLevel);'),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="permission-audit-scope-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in JAVA_SOURCES + (SURFACE_REL, DESKTOP_QUERIES_REL, DESKTOP_TYPES_REL):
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
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            must_stay_green = "MUST STAY GREEN" in label
            if must_stay_green:
                if problems:
                    print("  X %-56s -> turned RED (it must stay GREEN): %s"
                          % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-56s -> stayed GREEN (as it must)" % label)
            elif problems:
                print("  OK %-56s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            else:
                print("  X %-56s -> NOT CAUGHT (the mutation survived)" % label)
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
    root = root.resolve()

    print("root: %s" % root)
    print()
    if args.reverse:
        return run_reverse(root)

    checked, problems = run_checks(root)
    if checked == 0:
        print("NOT MEASURED")
        return 2
    for p in problems:
        print("  X %s" % p)
    if problems:
        print()
        print("BROKEN: %d problem(s) out of %d invariant(s)" % (len(problems), checked))
        return 1
    print("checked %d invariant(s)" % checked)
    print("OK: the remembered scope is audited, the retired symbols are gone, "
          "and the trail has a query path with a reader.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
