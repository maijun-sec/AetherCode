#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: the register documents' quoted sizes of the public-surface metrics-key
categories must match the manifest, and every size they quote must have an
owner.

★ WHY THIS GATE EXISTS ★
The peer session's 35th letter read the manifest at an OLD push and saw
39 / 6, while our own register quoted 36 / 3 -- the values from R420l, when
the surface was half the size it is now.  Both numbers were correct when
written; both were wrong by the time they were read.  The peer correctly
named the mechanism: "a number that rots silently".  The manifest is the ONE
source of these sizes, and the sizes move every time a counter is added.

So the rule is not "the number must be right" (that is a fact about one
moment, and it rots again).  The rule is:

  * a size quoted for one of these categories is EITHER
      (a) CURRENT  -- it says so ("currently" / the Chinese equivalents),
          and then it MUST equal the manifest's value, recomputed HERE; or
      (b) HISTORICAL -- it names its round (an R### marker on the same line),
          and then it is allowed to be any value, because a historical reading
          is a statement about the past and does not rot; or
      (c) neither  -- BROKEN.  A size with no owner is the defect.

★ AND THE CANONICAL COPY ★
The one place that may state the CURRENT sizes is the size table (the table
whose rows are named after the categories).  Its size cell must hold exactly
one integer, and it must equal the manifest's value.  A second copy of a
moving number is how the rot started.

★ THE THREE STATES ★
  0  OK            every size has an owner, and every current one is right
  1  BROKEN        a size has no owner, or a current one disagrees
  2  NOT MEASURED  the manifest or a register document could not be read --
                   **that is not green, it is "not measured"**

Usage:
  python -B scripts/check-register-public-surface-readings.py
  python -B scripts/check-register-public-surface-readings.py --reverse
Exit code: 0 / 1 / 2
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

_HERE = Path(__file__).resolve().parent
_ROOT = _HERE.parent
MANIFEST = "public-surface.json"
METRICS = ("aethercode/aethercode-core/src/main/java/org/aethercode/core"
           "/metrics/MetricsCollector.java")
REGISTERS = [
    "doc/tech-docs/blog-gap-status-2026-12-05.md",
    "doc/tech-docs/gap-register-r419-backlog.md",
]

CATEGORIES = (
    "metrics_snapshot_keys",
    "metrics_snapshot_key_symbols",
    "metrics_fidelity_probe_keys",
    "metrics_extras_container_keys",
)

# The Chinese anchors, spelled as escapes so this file stays pure ASCII.
ANCHOR_CURRENT = (u"\u73b0\u4e3a",          # "xian wei"
                  u"\u5f53\u524d",          # "dang qian"
                  "currently", "now")
SIZE_UNIT = (u"\u4e2a",                    # "ge"
             " keys", " key", " entries", " entry")
ROUND = re.compile(r"R\d{3}[a-z]?")

# Which governed numbers a line may be talking about.  A line that mentions a
# category (or the published face, or the literal / constant split) puts those
# governed numbers "in scope"; a current claim on that line must equal one of
# them.
SCOPE = {
    "metrics_snapshot_keys": re.compile(r"metrics_snapshot_keys"),
    "metrics_snapshot_key_symbols": re.compile(r"metrics_snapshot_key_symbols"),
    "metrics_fidelity_probe_keys": re.compile(r"metrics_fidelity_probe_keys"),
    "metrics_extras_container_keys": re.compile(r"metrics_extras_container_keys"),
    "published": re.compile(r"published face|published keys|publishes\b|"
                             + u"\u53d1\u5e03\u9762"
                             + u"|\u53d1\u5e03\u51fa\u6765\u7684\u952e"),
    "literal_keys": re.compile(r"\bliteral"),
    "constant_keys": re.compile(r"constant reference|constant-reference|"
                                 r"\bconstants\b"),
}


def governed(root: Path):
    """Recompute every governed size from the manifest and the source."""
    man_path = root / MANIFEST
    if not man_path.exists():
        return None, "the manifest is missing: %s" % man_path
    try:
        man = json.loads(man_path.read_text(encoding="utf-8"))
    except ValueError as exc:
        return None, "the manifest does not parse: %s" % exc
    cat = man.get("categories") or {}
    for name in CATEGORIES:
        if name not in cat or not cat[name]:
            return None, "the manifest has no '%s'" % name
    keys = set(cat["metrics_snapshot_keys"])
    symbols = set(cat["metrics_snapshot_key_symbols"])
    probes = set(cat["metrics_fidelity_probe_keys"])
    extras = cat["metrics_extras_container_keys"]
    published = keys | probes

    literal = constant = None
    src_path = root / METRICS
    if src_path.exists():
        code = src_path.read_text(encoding="utf-8", errors="replace")
        body = snapshot_body(code)
        if body is not None:
            lits = re.findall(r'put\(\s*"([^"]+)"', body)
            consts = re.findall(r"put\(\s*([A-Z][A-Z0-9_]*)\s*,", body)
            literal = len(set(lits))
            constant = len(set(consts))

    values = {
        "metrics_snapshot_keys": len(keys),
        "metrics_snapshot_key_symbols": len(symbols),
        "metrics_fidelity_probe_keys": len(probes),
        "metrics_extras_container_keys": len(extras),
        "published": len(published),
    }
    if literal is not None:
        values["literal_keys"] = literal
        values["constant_keys"] = constant
    return values, None


def snapshot_body(code: str):
    """The body of MetricsCollector.snapshot(), or None."""
    i = code.find("snapshot()")
    if i < 0:
        return None
    j = code.find("{", i)
    if j < 0:
        return None
    depth = 0
    for k in range(j, len(code)):
        if code[k] == "{":
            depth += 1
        elif code[k] == "}":
            depth -= 1
            if depth == 0:
                return code[j:k + 1]
    return None


def cells(row: str):
    """Split a markdown table row into cells (GFM: the outer pipes optional)."""
    text = row.strip()
    if text.startswith("|"):
        text = text[1:]
    if text.endswith("|"):
        text = text[:-1]
    return [c.strip() for c in text.split("|")]


def is_size_row(cells_list):
    if len(cells_list) < 2:
        return None
    head = cells_list[0].replace("`", "").replace("*", "").strip()
    return head if head in CATEGORIES else None


def size_claims(line: str):
    """(number, start_index) for every '<integer> <unit>' in the line."""
    out = []
    for m in re.finditer(r"(\d+)\s*(" + "|".join(re.escape(u) for u in SIZE_UNIT)
                         + r")", line):
        out.append((int(m.group(1)), m.start(1)))
    return out


def before(line: str, index: int):
    return line[:index]


def anchor_before(line: str, index: int):
    tail = before(line, index)
    for a in ANCHOR_CURRENT:
        if tail.rstrip().endswith(a):
            return a
    return None


def round_before(line: str, index: int):
    tail = before(line, index)
    found = ROUND.findall(tail)
    return found[-1] if found else None


def scope_of(line: str, values):
    out = []
    for name, rx in SCOPE.items():
        if name in values and rx.search(line):
            out.append(name)
    return out


def check_document(path: Path, values):
    """Returns (checked, problems) for one register document."""
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as exc:
        return 0, ["NOT MEASURED: %s could not be read: %s" % (path, exc)]
    problems = []
    checked = 0

    # -- the canonical size table: one integer, and it must be right -------
    for lineno, line in enumerate(text.splitlines(), 1):
        if not line.lstrip().startswith("|"):
            continue
        cl = cells(line)
        name = is_size_row(cl)
        if name is None:
            continue
        size_cell = cl[-1]
        ints = re.findall(r"\d+", size_cell)
        if len(ints) != 1:
            problems.append(
                "%s:%d -- the size cell of the `%s` row holds %d number(s) "
                "(%r): the canonical copy of a moving size must hold exactly "
                "one number, and the history belongs in the prose (each "
                "reading with its round)"
                % (path.name, lineno, name, len(ints), size_cell))
            continue
        got = int(ints[0])
        if got != values[name]:
            problems.append(
                "%s:%d -- the `%s` row says %d, the manifest says %d "
                "(recomputed from %s) -- the size moved and the copy did not"
                % (path.name, lineno, name, got, values[name], MANIFEST))
        else:
            checked += 1

    # -- every other size claim must have an owner ------------------------
    # ★ EVERY line is scanned, prose included ★ the first version skipped
    #   the non-table lines by mistake -- and the lines that carry the real
    #   claims are prose ("现为 39 个"), so the gate measured nothing there.
    for lineno, line in enumerate(text.splitlines(), 1):
        mentions = [c for c in CATEGORIES if c in line]
        if not mentions:
            continue
        for number, index in size_claims(line):
            anchor = anchor_before(line, index)
            if anchor is None:
                # ★ a historical reading is allowed to be any value, but it
                #   must name its round ★
                rnd = round_before(line, index)
                if rnd is not None:
                    checked += 1
                    continue
                problems.append(
                    "%s:%d -- the size %d has no owner: it neither says it is "
                    "current (%s) nor names the round it belongs to -- a size "
                    "with no owner rots silently"
                    % (path.name, lineno, number,
                       " / ".join(ANCHOR_CURRENT)))
                continue
            scope = scope_of(line, values)
            allowed = sorted({values[n] for n in scope})
            if number not in allowed:
                problems.append(
                    "%s:%d -- the size %d says it is current (%r), but the "
                    "manifest says %s for what this line talks about -- a "
                    "current size must equal the manifest"
                    % (path.name, lineno, number, anchor,
                       ", ".join(str(v) for v in allowed) or "(nothing in scope)"))
                continue
            checked += 1

    return checked, problems


def run_checks(root: Path):
    values, err = governed(root)
    if err:
        return 0, ["NOT MEASURED: %s" % err]
    problems = []
    checked = 0
    seen = 0
    for rel in REGISTERS:
        path = root / rel
        if not path.exists():
            problems.append("NOT MEASURED: the register document is missing: %s"
                            % path)
            continue
        seen += 1
        c, p = check_document(path, values)
        checked += c
        problems.extend(p)
    if not seen:
        problems.append("NOT MEASURED: no register document was found")
    return checked, problems


# ------------------------------------------------------------------ reverse
# ★ each mutation must turn the gate RED, and be caught by the rule it
#   claims to test (matched by the marker, not "anything red will do") ★
REVERSE_MUTATIONS = [
    ("1. a canonical size drifts away from the manifest",
     "doc/tech-docs/gap-register-r419-backlog.md",
     "| `metrics_snapshot_keys` | the published keys, EXCEPT the two the "
     "upstream ruled out of this list | 48 |",
     "| `metrics_snapshot_keys` | the published keys, EXCEPT the two the "
     "upstream ruled out of this list | 36 |",
     "the manifest says"),
    ("2. a current size stops matching the manifest",
     "doc/tech-docs/blog-gap-status-2026-12-05.md",
     u"\u73b0\u4e3a 48 \u4e2a",
     u"\u73b0\u4e3a 39 \u4e2a",
     "says it is current"),
    ("3. a size with no owner at all",
     "doc/tech-docs/gap-register-r419-backlog.md",
     "| `metrics_snapshot_keys` | the published keys, EXCEPT the two the "
     "upstream ruled out of this list | 48 |",
     "| `metrics_snapshot_keys` | the published keys, EXCEPT the two the "
     "upstream ruled out of this list | 48 " + u"\u4e2a" + " |",
     "has no owner"),
    ("4. the canonical size cell grows a second number",
     "doc/tech-docs/gap-register-r419-backlog.md",
     "| `metrics_extras_container_keys` | the key the metrics collector is "
     "STORED under in the context extras | 1 |",
     "| `metrics_extras_container_keys` | the key the metrics collector is "
     "STORED under in the context extras | 1 (was 1 at R420l) |",
     "must hold exactly one number"),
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
                print("  X %-52s -> caught, but for the WRONG reason (%s) -- "
                      "the mutation was not measured" % (label, problems[0][:90]))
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
                    help="mutate the register documents and assert each rule "
                         "is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    values, err = governed(root)
    if err:
        print("NOT MEASURED: %s" % err)
        return 2
    print("governed sizes (recomputed from %s and the source):" % MANIFEST)
    for name in sorted(values):
        print("  %-32s %s" % (name, values[name]))
    print()
    checked, problems = run_checks(root)
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every quoted size has an owner, and every current one equals "
          "the manifest.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
