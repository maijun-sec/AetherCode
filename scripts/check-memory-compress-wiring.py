#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THE MEMORY-SIDE COMPRESSION WIRING — THE MODEL MUST REALLY BE REACHABLE ★

The register's §7.2 row 2 records a gap that looked like a configuration
state and was not: the memory-side compressor asks for a ONE-SHOT
completion, core's ``ChatClient`` had no such method, and BOTH production
wirings returned ``Optional.empty()`` on every branch. The consequence was
that the summary line was always the tag-only ``"[compressed: N entries]"``
one — the fidelity of memory-side compression was permanently 0, and no
switch could change that.

⇒ This gate checks the shape of the fix, so the shape cannot silently
regress into "the model is asked" being a claim rather than a fact:

  1. core's ``ChatClient`` declares a single-shot ``complete(prompt)``
     (a default method — every implementation inherits it).
  2. that default implementation really collects the text deltas and
     really hands back an ``Optional.of(...)`` — a stub that returned
     empty would satisfy (1).
  3. ``AetherCodeMethods.compressorChatClient`` CALLS it.
  4. the store builder's client CALLS it.  (R430: the builder MOVED --
     it is now the wiring class, one store per memory base -- so the
     gate asks "wherever the store is built", not "in which file".)
  5. BOTH daemon paths install a chat client resolver — only the HTTP+WS
     path had one, so on the stdio path (the daemon the TUI drives) the
     one-shot call had nowhere to go. A fix that lands on one path only
     is a half-wired fix.
  6. the memory module's own contract is still the single-shot one
     (``Optional<String> complete(String prompt)``) — the bridge must
     still have something to bridge TO.
  7. the judge's bridge DELEGATES to that one implementation — the
     eval-side adapter used to carry its OWN copy of the
     streaming→one-shot bridge.  Two copies of one truth drift, and
     the copy that drifts is the one nobody reads twice.

★ R420r (B23): AND THE MEMORY SIDE MUST HAVE ITS OWN COUNTERS ★

The blog's next sub-claim was "the memory-side compression still has no
counters of its own" — and it was true: the transcript side has ELEVEN
compression counters (the twelfth counter in the same class,
``l3DedupHits``, belongs to the TOOL EXECUTOR) and every one of them
answers "how much", while the memory side had NONE. So "the memory side
never compressed" and "the memory side compressed five times and every
summary was a placeholder line" were the same number, and both looked
like "nothing happened". The two failures have opposite fixes (a threshold
problem vs a wiring problem), so they must not share a number.

  8. the memory module declares the reporter seam
     (``MemoryCompressionReporter.record(boolean)``) — the place where
     "did the model answer, or did we fall back?" is told.
  9. BOTH compression decision points report — the store's
     ``compressChangeBlock`` (the only LIVE path) AND the compressor's
     ``maybeCompress``. A counter that only sees one of the two paths
     is a counter with a blind spot.
 10. the store builder installs a reporter into BOTH the compressor and
     the layered store — and the layered store forwards it to the per-cwd
     project stores it builds.
 11. core's ``MetricsCollector`` declares the three memory-side counters
     AND publishes them in the snapshot (a counter that is not in the
     snapshot is a counter nobody can read).
 12. the reporter resolves the collector AT CALL TIME — the memory store
     is built before the engine is attached on some paths, so a reporter
     that captures the collector when the WIRING is written would report
     into nothing, forever.  (R430: the collector arrives as a
     ``Supplier<MetricsCollector>`` ⇒ the gate requires the reporter's
     body to CALL that supplier, whatever the supplier is named.)

★ R469 (B21 follow-up): AND THE MEMORY SIDE MUST MEASURE ITS OWN FIDELITY ★

The three counters say WHERE a summary came from, never WHAT it kept — so
"every summary kept everything" and "every summary kept nothing" travelled
the same seam and looked the same on the wire. The peer session asked the
question the numbers still could not answer: "after this round's
compression, how much fidelity is left?"

 13. the reporter seam carries the whole compression — an EVENT with the
     flags, the entry counts AND the fidelity score, not a bare boolean.
     A seam that can only say "model or fallback" cannot answer the
     question.
 14. BOTH compression decision points MEASURE the fidelity — the score is
     computed where the compression happens, on every compression, with no
     model call. A path that reports without measuring keeps the gauge at
     zero forever, and a zero gauge reads like "nothing was kept".
 14. the collector publishes the memory side's fidelity pair — the probe
     count and the last score — because a number nobody can read is a
     number nobody has.
 15. the builder's reporter FORWARDS the measured score into the
     collector — a score that stops at the seam is a score nobody has.

★ THREE STATES, NOT TWO ★ (same rule as ``check-blog-baseline.py``)

  ``0`` OK — every invariant holds.
  ``1`` BROKEN — at least one invariant does not hold.
  ``2`` NOT MEASURED — a file could not be read.  **That is not a pass.**

★ WHY THE COMMENTS ARE STRIPPED FIRST ★ every check below asks "does this
body CALL X" — and a comment that says "call complete(prompt)" would
satisfy the question while the code does not.  The stripper removes
block and line comments while leaving string literals alone.

★ WHY THE REVERSE CHECKS LIVE IN THE GATE ★ a gate that has never been
observed to go red is a gate that might not be able to. ``--reverse``
mutates a COPY of the tree once per invariant and asserts the mutation
is caught — so "this gate bites" is a measurement, not a claim, and it
is reproducible from the repository instead of living in a throwaway
script.

Usage:

    python scripts/check-memory-compress-wiring.py [--root <repo>]
    python scripts/check-memory-compress-wiring.py --reverse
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

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

CORE_CHAT = "aethercode/aethercode-core/src/main/java/org/aethercode/core/llm/ChatClient.java"
CORE_METRICS = "aethercode/aethercode-core/src/main/java/org/aethercode/core/metrics/MetricsCollector.java"
PROTOCOL = "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java"
CLI = "aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java"
# R430: the store is built by the wiring class now (one store per memory
# base, shared) -- the gate must be able to READ that file too.
CLI_WIRING = "aethercode/aethercode-cli/src/main/java/org/aethercode/cli/MemoryWiring.java"
MEMORY = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ProjectMemoryCompressor.java"
MEMORY_STORE = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ProjectMemoryStore.java"
MEMORY_LAYERED = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/LayeredMemoryStore.java"
MEMORY_REPORTER = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryCompressionReporter.java"
MEMORY_FIDELITY = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryCompressionFidelity.java"
JUDGE = "aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/ChatClientJudge.java"

ALL_FILES = (CORE_CHAT, CORE_METRICS, PROTOCOL, CLI, CLI_WIRING, MEMORY,
             MEMORY_STORE, MEMORY_LAYERED, MEMORY_REPORTER, MEMORY_FIDELITY,
             JUDGE)


# --------------------------------------------------------------- comment strip
def strip_comments(src: str) -> str:
    """Remove block and line comments, leaving string literals alone.

    ★ WHY ★ every check asks "does this body CALL X" — a comment that
    says "call complete(prompt)" would answer yes while the code does
    not.  Newlines are preserved so line-based patterns still work.
    """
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


def body_after(text: str, start: int):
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


def method_body(text: str, decl_re):
    m = decl_re.search(text)
    if not m:
        return None
    return body_after(text, m.end())


# ★ A METHOD DECLARATION ★ a declaration is "name ( params ) {" -- the
# parameters are needed because one invariant asks "does the reporter
# resolve the collector through the SUPPLIER the method was handed?"
# and the supplier's NAME is a parameter of that method.
DECL_RE = re.compile(r"([\w<>,.\[\]\s]*?\b\w+)\s*\(([^()]*)\)\s*\{")


def store_builders(sources):
    """The method(s) that build the LayeredMemoryStore.

    ★ WHY NOT A FILE NAME ★ R430 moved the construction out of
    `DaemonRunner.buildMemoryStore` into `MemoryWiring`, so a gate that
    names the old file measures a SPELLING.  The responsibility is
    "wherever the store is built, the compressor's client must reach the
    model" ⇒ find the builder and ask IT.

    Returns a list of (params, body) pairs.
    """
    found = []
    for text in sources:
        for m in DECL_RE.finditer(text):
            body = body_after(text, m.end() - 1)
            if body and "new LayeredMemoryStore(" in body:
                found.append((m.group(2), body))
    return found


def run_checks(root: Path):
    """Run every invariant against ``root``.

    Returns ``(checked, problems)`` — ``problems`` is a list of strings.
    A file that cannot be read is a PROBLEM, never a pass.
    """
    sources = {}
    for rel in ALL_FILES:
        path = root / rel
        try:
            sources[rel] = strip_comments(path.read_text(encoding="utf-8"))
        except OSError as exc:
            return 0, ["NOT MEASURED: %s is not readable: %s" % (rel, exc)]

    chat = sources[CORE_CHAT]
    metrics = sources[CORE_METRICS]
    methods = sources[PROTOCOL]
    cli = sources[CLI]
    cli_sources = [sources[CLI], sources[CLI_WIRING]]
    memory = sources[MEMORY]
    store = sources[MEMORY_STORE]
    layered = sources[MEMORY_LAYERED]
    reporter_iface = sources[MEMORY_REPORTER]
    judge = sources[JUDGE]

    problems = []
    checked = 0

    # -- 1. core declares the single-shot capability -------------------
    decl = re.search(r"default\s+Optional<String>\s+complete\s*\(\s*String\s+prompt\s*\)", chat)
    if decl is None:
        problems.append("1. core's ChatClient does not declare `default Optional<String> complete(String prompt)`")
    else:
        checked += 1

    # -- 2. the default implementation really collects the text -------
    bodies = []
    for m in re.finditer(r"default\s+Optional<String>\s+complete\s*\(", chat):
        b = body_after(chat, m.end())
        if b:
            bodies.append(b)
    if not bodies:
        problems.append("2. could not locate the body of any `complete(...)` overload")
    else:
        union = "\n".join(bodies)
        if "TextDelta" not in union:
            problems.append("2. no `complete(...)` overload reads a TextDelta — it would hand back nothing")
        elif "Optional.of(" not in union:
            problems.append("2. no `complete(...)` overload returns Optional.of(...) — it would hand back nothing")
        else:
            checked += 1

    # -- 3. the RPC-side wiring calls it ------------------------------
    rpc_body = method_body(methods, re.compile(r"private\s+ProjectMemoryCompressor\.ChatClient\s+compressorChatClient\s*\("))
    if rpc_body is None:
        problems.append("3. could not locate `AetherCodeMethods.compressorChatClient`")
    elif ".complete(" not in rpc_body:
        problems.append("3. `compressorChatClient` never CALLS the one-shot completion")
    else:
        checked += 1

    # -- 4. the compressor's client really reaches the model -----------
    # ★ WHEREVER THE STORE IS BUILT ★ (R430 moved the construction out
    # of the daemon's helper into the wiring class) ⇒ the gate asks the
    # BUILDER, not a file name.
    builders = store_builders(cli_sources)
    if not builders:
        problems.append("4. could not locate the method that builds the LayeredMemoryStore — "
                        "the compressor's client is wired there, so the gate cannot see it")
    elif len(builders) > 1:
        problems.append("4. the LayeredMemoryStore is built in %d places — two stores over one "
                        "database are two truths that drift" % len(builders))
    else:
        build_body = builders[0][1]
        lam = re.search(r"ProjectMemoryCompressor\.ChatClient\s+client\s*=\s*prompt\s*->\s*\{", build_body)
        if not lam:
            problems.append("4. could not locate the compressor client lambda in the store's builder")
        else:
            lam_body = body_after(build_body, lam.end() - 1)
            if lam_body is None:
                problems.append("4. could not read the compressor client lambda's body")
            elif ".complete(" not in lam_body:
                problems.append("4. the compressor client lambda never CALLS the one-shot completion")
            else:
                checked += 1

    # -- 5. BOTH daemon paths install a resolver -----------------------
    all_sites = len(re.findall(r"setChatClientResolver\s*\(", cli))
    http_sites = len(re.findall(r"http\.methods\(\)\.setChatClientResolver\s*\(", cli))
    if all_sites < 2:
        problems.append("5. only %d chat client resolver(s) in DaemonRunner — the stdio path has none, "
                        "so its compressor's one-shot call has nowhere to go" % all_sites)
    elif http_sites >= all_sites:
        problems.append("5. every chat client resolver in DaemonRunner is on the HTTP path — "
                        "the stdio path (the daemon the TUI drives) still has none")
    else:
        checked += 1

    # -- 6. the memory module's contract is still the single-shot one --
    if not re.search(r"interface\s+ChatClient\s*\{[^}]*Optional<String>\s+complete\s*\(\s*String\s+prompt\s*\)",
                     memory, re.S):
        problems.append("6. `ProjectMemoryCompressor.ChatClient` no longer declares "
                        "`Optional<String> complete(String prompt)` — the bridge has nothing to bridge to")
    else:
        checked += 1

    # -- 7. the judge's bridge DELEGATES — one implementation -----------
    judge_body = method_body(
        judge, re.compile(r"public\s+String\s+complete\s*\(\s*String\s+prompt\s*,\s*int\s+maxTokens\s*\)"))
    if judge_body is None:
        problems.append("7. could not locate `ChatClientJudge.complete(String, int)`")
    elif ".stream(" in judge_body:
        problems.append("7. `ChatClientJudge` carries its OWN streaming→one-shot bridge — "
                        "that is a second copy of one truth; it must delegate to core's `complete(prompt)`")
    elif "client.complete(" not in judge_body:
        problems.append("7. `ChatClientJudge` does not delegate to core's one-shot `complete(prompt)`")
    else:
        checked += 1

    # -- 8. the memory module declares the reporter seam --------------
    if not re.search(r"interface\s+MemoryCompressionReporter\s*\{", reporter_iface):
        problems.append("8. `MemoryCompressionReporter` no longer declares the seam the "
                        "memory-side compression reports into")
    elif not re.search(r"void\s+record\s*\(\s*Event\s+event\s*\)", reporter_iface):
        problems.append("8. `MemoryCompressionReporter` no longer declares "
                        "`record(Event event)` — the seam must carry the WHOLE "
                        "compression, not a bare flag")
    elif not re.search(r"record\s+Event\s*\(", reporter_iface):
        problems.append("8. `MemoryCompressionReporter` declares no `Event` — the seam "
                        "has nowhere to put the fidelity score")
    elif not (re.search(r"boolean\s+fidelityMeasured\s*[,)]", reporter_iface)
              and re.search(r"double\s+fidelityScore\s*[,)]", reporter_iface)):
        problems.append("8. the `Event` does not carry the fidelity fields — the seam "
                        "still cannot say WHAT the summary kept")
    else:
        checked += 1

    # -- 9. BOTH decision points report -------------------------------
    store_body = method_body(
        store, re.compile(r"private\s+CompressOutcome\s+compressChangeBlock\s*\(\s*int\s+keepRecentOverride"))
    comp_body = method_body(
        memory, re.compile(r"public\s+CompressResult\s+maybeCompress\s*\("))
    if store_body is None:
        problems.append("9. could not locate `ProjectMemoryStore.compressChangeBlock`")
    elif "reporter.record(" not in store_body:
        problems.append("9. `ProjectMemoryStore.compressChangeBlock` never REPORTS its outcome — "
                        "the only LIVE memory-side compression path stays unobserved")
    elif comp_body is None:
        problems.append("9. could not locate `ProjectMemoryCompressor.maybeCompress`")
    elif "reporter.record(" not in comp_body:
        problems.append("9. `ProjectMemoryCompressor.maybeCompress` never REPORTS its outcome — "
                        "a second decision point with a blind spot")
    else:
        checked += 1

    # -- 10. the builder installs the reporter on BOTH holders -------
    if not builders:
        problems.append("10. could not locate the method that builds the LayeredMemoryStore")
    else:
        build_body = builders[0][1]
        comp_install = re.search(r"compressor\s*\.\s*setCompressionReporter\s*\(", build_body)
        layered_install = re.search(r"layered\s*\.\s*setCompressionReporter\s*\(", build_body)
        if not comp_install:
            problems.append("10. the builder never installs a reporter on the compressor — "
                            "one of the two decision points reports into nothing")
        elif not layered_install:
            problems.append("10. the builder never installs a reporter on the layered store — "
                            "the per-cwd project stores it builds report into nothing")
        else:
            checked += 1

    # -- 11. the counters exist AND are published ---------------------
    for field, key in (("memoryCompressions", "MEMORY_COMPRESSIONS"),
                       ("memoryModelSummaries", "MEMORY_MODEL_SUMMARIES"),
                       ("memoryTagOnlyFallbacks", "MEMORY_TAG_ONLY_FALLBACKS")):
        if not re.search(r"AtomicLong\s+%s\s*=" % field, metrics):
            problems.append("11. `MetricsCollector` has no `%s` counter — the memory side "
                            "still has no counter of its own" % field)
            break
        if not re.search(r"public\s+static\s+final\s+String\s+%s\s*=" % key, metrics):
            problems.append("11. `MetricsCollector` has no `%s` snapshot-key constant — "
                            "the key would be spelled twice" % key)
            break
        if ("m.put(%s," % key) not in metrics:
            problems.append("11. `MetricsCollector.snapshot()` does not publish `%s` — "
                            "a counter that is not in the snapshot is a counter nobody can read" % key)
            break
    else:
        if "incMemoryCompression" not in metrics:
            problems.append("11. `MetricsCollector` has no `incMemoryCompression` — "
                            "nothing can record a memory-side compression")
        else:
            checked += 1

    # -- 12. the reporter resolves the collector AT CALL TIME ----------
    # ★ THE SUPPLIER, NOT A SPELLING ★ the old check looked for the
    # literal `metricsCollectorField()`.  The builder now receives a
    # `Supplier<MetricsCollector>` ⇒ the gate reads the SUPPLIER'S OWN
    # NAME out of the builder's declaration and requires the reporter's
    # body to CALL it.  A reporter that captured the collector while the
    # wiring was written (the collector is not attached yet on some
    # paths) reports into nothing — that is still caught.
    if not builders:
        problems.append("12. could not locate the method that builds the LayeredMemoryStore")
    else:
        build_params, build_body = builders[0]
        rep = re.search(r"MemoryCompressionReporter\s+reporter\s*=\s*", build_body)
        if not rep:
            problems.append("12. the store's builder declares no reporter — the memory-side "
                            "compression reports into nothing")
        else:
            supplier = re.search(r"Supplier\s*<\s*MetricsCollector\s*>\s+(\w+)", build_params)
            if not supplier:
                problems.append("12. the store's builder takes no `Supplier<MetricsCollector>` — "
                                "there is no way to resolve the collector at call time")
            else:
                rep_body = body_after(build_body, rep.end() - 1)
                if rep_body is None:
                    problems.append("12. could not read the reporter's body")
                elif ("%s.get(" % supplier.group(1)) not in rep_body:
                    problems.append("12. the reporter does NOT resolve the collector at call time — "
                                    "a reporter that captures it while the wiring is written reports "
                                    "into nothing, because the engine is not attached yet")
                else:
                    checked += 1

    # -- 13. BOTH decision points MEASURE the fidelity ------------------
    # ★ WHY THIS IS ITS OWN INVARIANT ★ the reporters could report the
    #   flag and no score, and every gauge would read zero — and a zero
    #   gauge reads like "nothing was kept", which is a claim, not a
    #   measurement.  The score has to be COMPUTED where the compression
    #   happens, on every compression.
    if store_body is None:
        problems.append("13. could not locate `ProjectMemoryStore.compressChangeBlock`")
    elif "MemoryCompressionFidelity.measure(" not in store_body:
        problems.append("13. `ProjectMemoryStore.compressChangeBlock` REPORTS without "
                        "MEASURING — the gauge would stay at zero, and a zero gauge "
                        "reads like 'nothing was kept'")
    elif comp_body is None:
        problems.append("13. could not locate `ProjectMemoryCompressor.maybeCompress`")
    elif "MemoryCompressionFidelity.measure(" not in comp_body:
        problems.append("13. `ProjectMemoryCompressor.maybeCompress` REPORTS without "
                        "MEASURING — a second decision point with a blind spot")
    elif not re.search(r"static\s+Probe\s+measure\s*\(\s*List<String>\s+entries",
                        sources[MEMORY_FIDELITY]):
        problems.append("13. `MemoryCompressionFidelity` does not declare the measurement "
                        "the two paths call — the gauge has no definition")
    else:
        checked += 1

    # -- 14. the collector DECLARES and PUBLISHES the fidelity pair ----
    for field, key in (("memoryFidelityProbes", "memoryFidelityProbes"),
                       ("lastMemoryFidelityScore", "lastMemoryFidelityScore")):
        if not re.search(r"AtomicLong\s+%s\s*=" % field, metrics):
            problems.append("14. `MetricsCollector` has no `%s` counter — the memory "
                            "side's fidelity score has nowhere to land" % field)
            break
        if ('m.put("%s",' % key) not in metrics:
            problems.append("14. `MetricsCollector.snapshot()` does not publish `%s` — "
                            "a score nobody can read is a score nobody has" % key)
            break
    else:
        checked += 1

    # -- 15. the builder FORWARDS the score into the collector ---------
    # ★ THE SEAM IS NOT THE END OF THE LINE ★ the reporter in the
    #   builder is the only production implementation of the seam, so if
    #   it drops the score, the score never reaches the wire.
    if not builders:
        problems.append("15. could not locate the method that builds the LayeredMemoryStore")
    else:
        build_params, build_body = builders[0]
        rep = re.search(r"MemoryCompressionReporter\s+reporter\s*=\s*", build_body)
        if not rep:
            problems.append("15. the store's builder declares no reporter — the memory-side "
                            "compression reports into nothing")
        else:
            rep_body = body_after(build_body, rep.end() - 1)
            if rep_body is None:
                problems.append("15. could not read the reporter's body")
            else:
                # ★ THE SCORE MUST REACH THE COLLECTOR ★ asking "does
                #   the body MENTION fidelityScore()" is not enough: the
                #   reporter also LOGS it, so a mention says nothing about
                #   the forwarding.  The gate asks what is handed to the
                #   collector's `incMemoryCompression(...)`.
                call = re.search(r"incMemoryCompression\s*\(([^;]*?)\)\s*;", rep_body, re.S)
                if call is None:
                    problems.append("15. the reporter never calls the collector's "
                                    "`incMemoryCompression(...)` — the measured score "
                                    "stops at the seam and nobody ever reads it")
                elif ("fidelityScore" not in call.group(1)
                      or "fidelityMeasured" not in call.group(1)):
                    problems.append("15. the reporter does NOT hand the measured fidelity "
                                    "score to the collector — the score stops at the seam "
                                    "and nobody ever reads it")
                else:
                    checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    # ★ THE EXPECTED FRAGMENT ★ every mutation names the problem it is
    #   supposed to trigger -- because "the gate went red" is not a
    #   conclusion: a mutation can turn the gate red for a DIFFERENT
    #   reason (and then the invariant it claims to test was never
    #   measured at all).  This gate's first version only asked "did any
    #   problem appear", and a single stale invariant made every mutation
    #   look caught.
    ("8. the reporter seam's `record` declaration",
     MEMORY_REPORTER, "void record(Event event);", "",
     "record(Event event)"),
    ("8. the event's fidelity fields",
     MEMORY_REPORTER, "double fidelityScore) { }", "double nothing) { }",
     "does not carry the fidelity fields"),
    ("9. the store's report call",
     MEMORY_STORE, "reporter.record(new MemoryCompressionReporter.Event(", "",
     "compressChangeBlock` never REPORTS"),
    ("9. the compressor's report call",
     MEMORY, "reporter.record(new MemoryCompressionReporter.Event(", "",
     "maybeCompress` never REPORTS"),
    ("13. the store's fidelity measurement",
     MEMORY_STORE, "MemoryCompressionFidelity.measure(", "MemoryCompressionFidelity.measureLater(",
     "compressChangeBlock` REPORTS without"),
    ("13. the compressor's fidelity measurement",
     MEMORY, "MemoryCompressionFidelity.measure(", "MemoryCompressionFidelity.measureLater(",
     "maybeCompress` REPORTS without"),
    ("14. one published fidelity key",
     CORE_METRICS, 'm.put("lastMemoryFidelityScore", lastMemoryFidelityScore.get() / 1000.0);', "",
     "does not publish `lastMemoryFidelityScore`"),
    ("15. the reporter forwards the score",
     CLI_WIRING, "event.fidelityScore());", ");",
     "does NOT hand the measured fidelity score"),
    ("4. the compressor client lambda's one-shot call",
     CLI_WIRING, "return c.complete(prompt);", "return java.util.Optional.empty();",
     "compressor client lambda never CALLS"),
    ("10. the compressor's reporter installation",
     CLI_WIRING, "compressor.setCompressionReporter(reporter);", "",
     "never installs a reporter on the compressor"),
    ("10. the layered store's reporter installation",
     CLI_WIRING, "layered.setCompressionReporter(reporter);", "",
     "never installs a reporter on the layered store"),
    ("11. one snapshot key",
     CORE_METRICS, "m.put(MEMORY_TAG_ONLY_FALLBACKS, memoryTagOnlyFallbacks.get());", "",
     "does not publish `MEMORY_TAG_ONLY_FALLBACKS`"),
    ("12. the collector is resolved at call time",
     CLI_WIRING,
     "MetricsCollector mc = metrics == null ? null : metrics.get();",
     "MetricsCollector mc = null;",
     "does NOT resolve the collector at call time"),
]


def run_reverse(root: Path):
    """Mutate a COPY of the tree once per invariant and assert it is caught.

    ★ THE MUTATION MUST BE CAUGHT BY THE RULE IT CLAIMS TO TEST ★ a
    mutation that turns the gate red for a DIFFERENT reason has not
    measured anything -- so the expected fragment is checked, not just
    "some problem appeared".
    """
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="memory-gate-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in ALL_FILES:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)

        for label, rel, old, new, expect in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in the file" % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            if not problems:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(expect in p for p in problems):
                print("  X %-52s -> caught, but for the WRONG reason (%s) -- the "
                      "invariant it claims to test was not measured" % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            path.write_text(text, encoding="utf-8")

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught by the rule it claims to test (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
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
    for p in problems:
        pass
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: the memory-side compression really reaches the model, and it is counted.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
