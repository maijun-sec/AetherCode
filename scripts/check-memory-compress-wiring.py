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
  4. ``DaemonRunner.buildMemoryStore``'s client CALLS it.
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

★ THREE STATES, NOT TWO ★ (same rule as ``check-blog-baseline.py``)

  ``0`` OK — every invariant holds.
  ``1`` BROKEN — at least one invariant does not hold.
  ``2`` NOT MEASURED — a file could not be read.  **That is not a pass.**

★ WHY THE COMMENTS ARE STRIPPED FIRST ★ every check below asks "does this
body CALL X" — and a comment that says "call complete(prompt)" would
satisfy the question while the code does not.  The stripper removes
block and line comments while leaving string literals alone.

Usage:

    python scripts/check-memory-compress-wiring.py [--root <repo>]
"""

import argparse
import re
import sys
from pathlib import Path

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

CORE_CHAT = "aethercode/aethercode-core/src/main/java/org/aethercode/core/llm/ChatClient.java"
PROTOCOL = "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java"
CLI = "aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java"
MEMORY = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ProjectMemoryCompressor.java"
JUDGE = "aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/ChatClientJudge.java"

fail = []
checked = 0


def bad(msg):
    fail.append(msg)
    print("  X " + msg)


def ok(msg):
    print("  . " + msg)


# --------------------------------------------------------------- comment strip
def strip_comments(src: str) -> str:
    """Remove block and line comments; leave string literals untouched."""
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == '"':
            # a string literal — copy it verbatim (escapes included)
            out.append(c)
            i += 1
            while i < n:
                out.append(src[i])
                if src[i] == "\\" and i + 1 < n:
                    out.append(src[i + 1])
                    i += 2
                    continue
                if src[i] == '"':
                    i += 1
                    break
                i += 1
            continue
        if c == "'":
            out.append(c)
            i += 1
            while i < n:
                out.append(src[i])
                if src[i] == "\\" and i + 1 < n:
                    out.append(src[i + 1])
                    i += 2
                    continue
                if src[i] == "'":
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


def body_after(text: str, start: int):
    """The ``{ ... }`` block whose opening brace follows `start`."""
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
                return text[i:j + 1]
        j += 1
    return None


def method_body(text: str, decl_re):
    """The body of the method whose declaration matches `decl_re`.

    ★ Located BY THE DECLARATION, not by the shape of its text — a file
    can hold several same-shaped blocks, and a checker that picks the
    wrong one measures nothing.
    """
    m = decl_re.search(text)
    if not m:
        return None
    return body_after(text, m.end())


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    sources = {}
    for rel in (CORE_CHAT, PROTOCOL, CLI, MEMORY, JUDGE):
        path = root / rel
        try:
            sources[rel] = strip_comments(path.read_text(encoding="utf-8"))
        except OSError as exc:
            print("NOT MEASURED: %s is not readable: %s" % (rel, exc))
            return 2

    chat = sources[CORE_CHAT]
    methods = sources[PROTOCOL]
    cli = sources[CLI]
    memory = sources[MEMORY]
    judge = sources[JUDGE]

    print("root: %s" % root)
    print()

    # -- 1. core declares the single-shot capability -------------------
    global checked
    decl = re.search(r"default\s+Optional<String>\s+complete\s*\(\s*String\s+prompt\s*\)", chat)
    if decl is None:
        bad("1. core's ChatClient does not declare `default Optional<String> complete(String prompt)`")
    else:
        checked += 1
        ok("1. core's ChatClient declares the single-shot `complete(prompt)`")

    # -- 2. the default implementation really collects the text -------
    # ★ THE OVERLOADS' BODIES ARE TAKEN TOGETHER ★ the one-arg form may
    # legitimately delegate to the two-arg one (that is the shape it has
    # today), so looking at one body alone would measure the wrong thing
    # — and a checker that measures the wrong thing is worse than none.
    bodies = []
    for m in re.finditer(r"default\s+Optional<String>\s+complete\s*\(", chat):
        b = body_after(chat, m.end())
        if b:
            bodies.append(b)
    if not bodies:
        bad("2. could not locate the body of any `complete(...)` overload")
    else:
        union = "\n".join(bodies)
        has_delta = "TextDelta" in union
        has_of = "Optional.of(" in union
        if not has_delta:
            bad("2. no `complete(...)` overload reads a TextDelta — it would hand back nothing")
        elif not has_of:
            bad("2. no `complete(...)` overload returns Optional.of(...) — it would hand back nothing")
        else:
            checked += 1
            ok("2. the `complete(...)` overloads collect the text deltas and hand them back")

    # -- 3. the RPC-side wiring calls it ------------------------------
    rpc_body = method_body(methods, re.compile(r"private\s+ProjectMemoryCompressor\.ChatClient\s+compressorChatClient\s*\("))
    if rpc_body is None:
        bad("3. could not locate `AetherCodeMethods.compressorChatClient`")
    elif ".complete(" not in rpc_body:
        bad("3. `compressorChatClient` never CALLS the one-shot completion")
    else:
        checked += 1
        ok("3. `compressorChatClient` calls the one-shot completion")

    # -- 4. the daemon-side wiring calls it ---------------------------
    build_body = method_body(
        cli, re.compile(r"static\s+org\.aethercode\.memory\.LayeredMemoryStore\s+buildMemoryStore\s*\("))
    if build_body is None:
        bad("4. could not locate `DaemonRunner.buildMemoryStore`")
    else:
        lam = re.search(r"ProjectMemoryCompressor\.ChatClient\s+client\s*=\s*prompt\s*->\s*\{", build_body)
        if not lam:
            bad("4. could not locate the compressor client lambda inside `buildMemoryStore`")
        else:
            lam_body = body_after(build_body, lam.end() - 1)
            if lam_body is None:
                bad("4. could not read the compressor client lambda's body")
            elif ".complete(" not in lam_body:
                bad("4. the compressor client lambda never CALLS the one-shot completion")
            else:
                checked += 1
                ok("4. the daemon's compressor client lambda calls the one-shot completion")

    # -- 5. BOTH daemon paths install a resolver -----------------------
    all_sites = len(re.findall(r"setChatClientResolver\s*\(", cli))
    http_sites = len(re.findall(r"http\.methods\(\)\.setChatClientResolver\s*\(", cli))
    if all_sites < 2:
        bad("5. only %d chat client resolver(s) in DaemonRunner — the stdio path has none, "
            "so its compressor's one-shot call has nowhere to go" % all_sites)
    elif http_sites >= all_sites:
        bad("5. every chat client resolver in DaemonRunner is on the HTTP path — "
            "the stdio path (the daemon the TUI drives) still has none")
    else:
        checked += 1
        ok("5. both daemon paths install a chat client resolver (%d site(s), %d of them on the HTTP path)"
           % (all_sites, http_sites))

    # -- 6. the memory module's contract is still the single-shot one --
    if not re.search(r"interface\s+ChatClient\s*\{[^}]*Optional<String>\s+complete\s*\(\s*String\s+prompt\s*\)",
                     memory, re.S):
        bad("6. `ProjectMemoryCompressor.ChatClient` no longer declares "
            "`Optional<String> complete(String prompt)` — the bridge has nothing to bridge to")
    else:
        checked += 1
        ok("6. the memory module's contract is still the single-shot completion")

    # -- 7. the judge's bridge DELEGATES — one implementation -----------
    # ★ THE SECOND COPY ★ core.eval.ChatClientJudge used to carry its own
    # streaming→one-shot bridge.  It is the same truth as core's
    # `complete(prompt)`, so it must DELEGATE: a judge that keeps its own
    # copy is a copy that drifts (it already drifted once — it did not
    # fail-closed on an errored call).
    judge_body = method_body(
        judge, re.compile(r"public\s+String\s+complete\s*\(\s*String\s+prompt\s*,\s*int\s+maxTokens\s*\)"))
    if judge_body is None:
        bad("7. could not locate `ChatClientJudge.complete(String, int)`")
    elif ".stream(" in judge_body:
        bad("7. `ChatClientJudge` carries its OWN streaming→one-shot bridge — "
            "that is a second copy of one truth; it must delegate to core's `complete(prompt)`")
    elif "client.complete(" not in judge_body:
        bad("7. `ChatClientJudge` does not delegate to core's one-shot `complete(prompt)`")
    else:
        checked += 1
        ok("7. the judge's bridge delegates to core's one-shot completion (one implementation)")

    print()
    print("checked %d invariant(s)" % checked)
    if fail:
        print("BROKEN: %d problem(s)" % len(fail))
        return 1
    print("OK: the memory-side compression really reaches the model.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
