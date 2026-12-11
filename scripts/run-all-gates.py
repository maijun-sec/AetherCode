#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE gate list -- one copy, in the repository, executable.

★ WHY THIS FILE EXISTS ★

★ THE LIST MUST LIVE IN THE REPOSITORY, AND THERE MUST BE EXACTLY ONE ★
The gates in this repository were run by a helper script that lived in a
GITIGNORED scratch directory (``.aethercode/w76/rungates.py``).  That is a
list nobody else can see, nobody else can run, and no reviewer can check --
and the gate COUNT that appeared in the prose (``AGENTS.md``) was a second
copy of the same fact, already stale (it said 23 while 32 gates existed).

The peer session found exactly this shape in its own repository: two copies
of a gate list, one of them in a README table, which had already drifted
once -- so one gate was never run automatically.  Its lesson: "the manifest
must live in the repository, and there must be only one; a table is not the
manifest."

★ THIS FILE IS THE MANIFEST ★ it is the single authoritative list of the
repository's gates.  ``scripts/check-gate-manifest.py`` checks that this
file and the repository agree, in BOTH directions:

  * every gate the manifest lists exists in the repository;
  * every gate the repository contains is listed by the manifest.

⇒ a gate added to the repository but not to the manifest is a real finding
(the gate would never run), and a manifest entry pointing at a deleted file
is a real finding too.

★ THE MANIFEST IS DATA, NOT CODE ★ the gate list below is a literal, so
this file can be read without executing it.  Each entry says how the gate
is run (``python``/``node``), what it is about, and -- for the ones that do
not belong to the default set -- why they are not in it.

★ WHAT IS IN THE DEFAULT SET ★ every gate that can run unattended in a
checkout, with no build and no network.  A gate that needs a built jar, a
running daemon or a network is listed under ``EXCLUDED`` with the reason --
an exclusion has to be visible and explained, or it is the same defect as
a gate that is never run.

Usage:
    python -B scripts/run-all-gates.py                 # run them all
    python -B scripts/run-all-gates.py --list          # print the manifest
    python -B scripts/run-all-gates.py --only <name>   # run one gate
Exit code: 0 all green / 1 something failed / 2 could not measure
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
# The above copyright notice and this permission notice shall be included in
# all copies or substantial portions of the Software.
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
import subprocess
import sys
import time
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_HERE = Path(__file__).resolve().parent
_ROOT = _HERE.parent

# ───────────────────────────── the manifest ─────────────────────────────
# (path, runner, one-line description)
#
# ★ THE ORDER IS THE ORDER THE GATES ARE RUN IN ★ a cheap gate first, so a
# broken tree is reported by the cheapest thing that can report it.
GATES = [
    ("scripts/check-repo-encoding.py", "python",
     "source files are UTF-8, LF, no BOM, no replacement characters"),
    ("scripts/check_mixed_eol.py", "python",
     "no file mixes CRLF and LF inside itself"),
    ("scripts/check-gate-skip-semantics.py", "python",
     "the skip list prunes the walk, instead of filtering its result"),
    ("scripts/check-no-backup-artifacts.py", "python",
     "no backup/temp artifacts are tracked"),
    ("scripts/check-reader-criterion.py", "python",
     "a 'has no caller' claim is measured by the reader's own criterion"),
    ("scripts/check-description-truth.py", "python",
     "descriptions of permissions/tools/etc. say what the code does"),
    ("scripts/check-tool-description-truth.py", "python",
     "tool descriptions state the defaults the code uses"),
    ("scripts/check-write-guard-vocabulary.py", "python",
     "the write guard speaks the tool's vocabulary, and does not edit the caller's map"),
    ("scripts/check-preview-note-codes.py", "python",
     "the daemon says WHICH reason a preview is unknown; each renderer says what it is called"),
    ("scripts/check-credential-names-claim.py", "python",
     "the credential-name rule is described truthfully"),
    ("scripts/check-metrics-counter-batches.py", "python",
     "every metrics counter carries a batch marker and says the truth"),
    ("scripts/check-compression-metric-readers.py", "python",
     "the compression counters have real readers"),
    ("scripts/check-decomposition-gauges.py", "python",
     "the decomposition gauges are measured, not declared"),
    ("scripts/check-public-surface-metrics-keys.py", "python",
     "the published metrics keys are the ones the snapshot publishes"),
    ("scripts/check-permission-risk-level.py", "python",
     "the risk level has one owner and one vocabulary"),
    ("scripts/check-consent-options.py", "python",
     "the consent matrix has one owner and both renderers render it"),
    ("scripts/check-item-slug-uniqueness.py", "python",
     "every item-level row of the gap register carries its own stable slug"),
    ("scripts/check-blog-register-status.py", "python",
     "every item-level row of the gap register carries a status, and the two copies agree"),
    ("scripts/check-compaction-telemetry.py", "python",
     "the engine publishes its compactions, the daemon wires them, and the event carries a timestamp"),
    ("scripts/check-compact-default-cap.py", "python",
     "the default compaction cap has one owner, and every caller reads that owner"),
    ("scripts/check-permission-audit-wiring.py", "python",
     "every permission decision is written down, in one trail, by a producer that exists"),
    ("scripts/check-permission-audit-scope.py", "python",
     "the remembered scope is audited, the retired symbols are gone, and the trail has a query path"),
    ("scripts/check-plan-review.py", "python",
     "the daemon path has a plan review, one owner, and a reader that draws it"),
    ("scripts/check-tool-adapter-permission.py", "python",
     "every tool-execution path is gated by the permission policy"),
    ("scripts/check-permission-gate.py", "python",
     "the permission judgement lives in one place, and every path asks it"),
    ("scripts/check-broken-policy-fail-closed.py", "python",
     "a broken permission policy closes the mutating half, and every path says so"),
    ("scripts/check-memory-decay-scope.py", "python",
     "the decay pass reaches every project scope, not only the current one"),
    ("scripts/check-project-registry.py", "python",
     "the product keeps its own list of projects, and the daemon hands over both halves"),
    ("scripts/check-register-pointer-slugs.py", "python",
     "every section-7.2 pointer names the row it points at, in two coordinates"),
    ("scripts/check-register-article-column.py", "python",
     "every section-7.2 row names the blog article it came from, and an open gap claims no change"),
    ("scripts/check-register-peer-claims.py", "python",
     "every claim the register makes about the blog's articles is still true at the recorded baseline"),
    ("scripts/check-intent-capability-axis.py", "python",
     "the deliverable's form is a second signal, and it stays one"),
    ("scripts/check-verdict-surface.py", "python",
     "the TUI shows the daemon's verdict, and the pin is the pin"),
    ("scripts/check-verdict-reason.py", "python",
     "the published reason names every axis that spoke"),
    ("scripts/check-verdict-recognized.py", "python",
     "the verdict-level answer travels, and the reason travels with the turn"),
    ("scripts/check-register-public-surface-readings.py", "python",
     "every published-surface reading has an owner (a round)"),
    ("scripts/check-rpc-published-surface.py", "python",
     "the published RPC surface IS the served surface, both ways"),
    ("scripts/check-rpc-tag-map.py", "python",
     "every served RPC name carries a tag"),
    ("scripts/check-transport-parity.py", "python",
     "stdio and HTTP+WS serve the same surface"),
    ("scripts/check-desktop-rpc-surface.py", "python",
     "the desktop's RPC calls land on methods the daemon serves"),
    ("scripts/check-desktop-session-entry.py", "python",
     "the desktop's session entry points are reachable"),
    ("scripts/check-desktop-reachability.py", "python",
     "every desktop component is reachable from the entry point"),
    ("scripts/check-desktop-dead-exports.py", "python",
     "every desktop export has a production caller"),
    ("aethercode-tui/scripts/test/r450-dead-exports.test.mjs", "node-test",
     "every TUI component export has a production caller"),
    ("scripts/check-desktop-dead-css.py", "python",
     "no dead CSS class in the desktop shell"),
    ("scripts/check-desktop-ui-promises.py", "python",
     "the UI does not promise what it does not render"),
    ("scripts/check-gate-manifest.py", "python",
     "the gate list lives in the repository, and there is only one of it"),
    ("scripts/check-gate-shape-claims.py", "python",
     "a gate-shape number in the register names a real gate and carries its round"),
    ("scripts/check-retired-surfaces.py", "python",
     "the retired surfaces stay retired"),
    ("scripts/check-tui-summary-contract.py", "python",
     "the TUI's summary contract matches the daemon's"),
    ("scripts/check-tui-suite.py", "python",
     "the TUI's own test suite (everything but the mutation batteries)"),
    ("scripts/check-memory-engine-wiring.py", "python",
     "the memory engine is wired into the engine"),
    ("scripts/check-memory-decay-path.py", "python",
     "the decay has one trigger, and it never runs on the query thread"),
    ("scripts/check-memory-recall-gauge.py", "python",
     "the recall has a gauge, and it measures the live retrieval chain"),
    ("scripts/check-memory-compress-wiring.py", "python",
     "the memory-side compression reaches the model"),
    ("scripts/check-memory-audit-coverage.py", "python",
     "the memory audit covers what it claims to"),
    ("scripts/check-sandbox-boundaries.py", "python",
     "the sandbox boundaries hold"),
    ("scripts/check-skill-sample-clean.py", "python",
     "no skill-sample residual, and the recurrence path is closed"),
    ("scripts/check-bundle.py", "python",
     "no retired data directory in the source or the bundle"),
    ("scripts/check-blog-baseline.py", "python",
     "the blog register's baseline readings still match"),
    ("scripts/check-blog-gap-labels.py", "python",
     "the blog register's gap labels are consistent"),
    ("scripts/check-blog-register-baseline.py", "python",
     "the blog register's readings have a baseline and an owner"),
    ("scripts/check-blog-register-selfcheck.py", "python",
     "the blog register's self-check passes"),
    ("scripts/check-jsdoc-in-comments.mjs", "node",
     "no Javadoc syntax inside a // comment"),
]

# ★ GATES THAT ARE NOT IN THE DEFAULT SET ★ each one says why.  An
# exclusion that cannot explain itself is indistinguishable from a gate
# that nobody runs -- which is the defect this manifest exists to end.
EXCLUDED = [
    ("scripts/verify_jar_r277_fix.py",
     "verifies the BYTECODE of a built release jar (needs `mvn package` "
     "first, and asserts on a jar that changes every build) -- it is a "
     "release-time verifier, not a source gate"),
    ("aethercode-tui/scripts/test/run-suite.mjs",
     "★ THE TUI SUITE'S MUTATION BATTERIES are not in the default set: each "
     "of the 7 *-mutation.test.mjs files bundles and renders the WHOLE APP "
     "once per case (~2-5 min each), which is the whole reason the suite "
     "takes half an hour. Run them with `npm --prefix aethercode-tui run "
     "test:mutations`. ★ THE REST OF THE SUITE IS IN THE DEFAULT SET "
     "(scripts/check-tui-suite.py) -- ★ before R477 the whole TUI suite was "
     "in NEITHER list, and R474 shipped a RED TUI suite with this manifest "
     "reporting every gate green"),
]


def _run(cmd, cwd):
    """Run one command; return (exit code, output tail)."""
    try:
        p = subprocess.run(cmd, cwd=str(cwd), capture_output=True, timeout=1800)
    except subprocess.TimeoutExpired:
        return 124, "TIMEOUT after 1800s"
    out = (p.stdout.decode("utf-8", "replace")
           + p.stderr.decode("utf-8", "replace")).strip()
    tail = " | ".join(x.strip() for x in out.splitlines() if x.strip())[-400:]
    return p.returncode, tail


def _interpreter(runner):
    if runner == "python":
        return sys.executable
    if runner == "node":
        return "node"
    if runner == "node-test":
        return "node"
    return runner


def _command(runner, rel):
    """The argv for one gate.

    ★ ★ "-B" IS A PYTHON FLAG, NOT A NODE FLAG ★ the first draft passed
    it to both, and Node rejected it ("node: bad option: -B") -- so the
    one Node gate in the manifest failed for a reason that has nothing to
    do with what it checks.  ★ A gate that fails for the wrong reason
    trains people to ignore it, so the flag belongs to the interpreter
    that understands it.

    ★ ★ "node-test" RUNS A TEST FILE ★ Node's own test runner needs the
    ``--test`` flag; a plain ``node file.mjs`` would execute the file's
    top level and never run a single test.  ⇒ A gate listed as
    ``node-test`` is run as ``node --test <file>``.
    """
    if runner == "python":
        return [sys.executable, "-B", rel]
    if runner == "node-test":
        return [_interpreter(runner), "--test", rel]
    return [_interpreter(runner), rel]


def do_list():
    print("THE GATE MANIFEST (scripts/run-all-gates.py) -- %d gate(s)" % len(GATES))
    print()
    for rel, runner, desc in GATES:
        print("  %-52s [%s] %s" % (rel, runner, desc))
    print()
    print("NOT in the default set (%d), each with a reason:" % len(EXCLUDED))
    for rel, why in EXCLUDED:
        print("  %-52s %s" % (rel, why))
    return 0


def do_run(only=None):
    gates = GATES
    if only:
        gates = [g for g in GATES if only in g[0]]
        if not gates:
            print("no gate matches %r" % only)
            return 2
    failed = []
    unmeasured = []
    started = time.time()
    print("running %d gate(s) from the manifest" % len(gates))
    print()
    for rel, runner, desc in gates:
        path = _ROOT / rel
        if not path.exists():
            print("  2   %-52s  NOT MEASURED (the file is not there)" % rel)
            unmeasured.append(rel)
            continue
        code, tail = _run(_command(runner, rel), _ROOT)
        mark = {0: "0", 1: "1", 2: "2"}.get(code, str(code))
        print("  %-4s %-52s  %s" % (mark, rel, desc))
        if code != 0:
            print("       >> %s" % tail)
        if code == 2:
            unmeasured.append(rel)
        elif code != 0:
            failed.append(rel)
    print()
    print("gates=%d  failed=%d  not-measured=%d  (%.1fs)"
          % (len(gates), len(failed), len(unmeasured), time.time() - started))
    for rel in failed:
        print("  NOT GREEN: %s" % rel)
    for rel in unmeasured:
        print("  NOT MEASURED: %s" % rel)
    if unmeasured:
        return 2
    return 1 if failed else 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--list", action="store_true", help="print the manifest")
    ap.add_argument("--only", default=None, help="run only the gates matching this")
    args = ap.parse_args()
    if args.list:
        return do_list()
    return do_run(args.only)


if __name__ == "__main__":
    sys.exit(main())
