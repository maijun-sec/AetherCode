#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：每个被发布的压缩计数器都得有一个读者。

★ WHY THIS GATE EXISTS ★ 守护进程从 R718 起就在发布压缩计数器
（`l1Offloads` / `l5Compacts` / `memoryCompressions` …），而**一个渲染端
也没有读它们**：

  * TUI 的 `/metrics` 把整个快照原样倒出来 —— 读者看到的是
    `l5Compacts  0`，一个没有含义的数；
  * 桌面端的 `MetricsSnapshot` 类型**一个压缩键都没声明**；
  * `MetricsCollector` 自己的注释承诺了一个**不存在的 UI**：
    "L1 offload saved 12K chars" / "L4 stripped 200 oldest" /
    "L5 summarised at 140K tokens"。

⇒ 一个没人读的计数器，是一个没人能据以行动的数字。

★ 家族是怎么定出来的 —— 两种推导，必须一致 ★

  A. **轮次标记**：字段声明的 javadoc 里带 `R718` / `R719` / `R419q` /
     `R420r` 的那些字段（L1-L5 流水线、会话锚点、保真量具、记忆侧）。
  B. **递增方法**：被 `incL1` / `incL2` / `incL3` / `incL4` / `incL5` /
     `incCompact` / `incAnchor` / `incMemory` / `incFidelity` 这些方法
     累加的那些字段。

⇒ 两条路各自独立 ⇒ **它们必须给出同一个集合** ⇒ ⇒ **门禁里没有一份手抄
的清单**（手抄的那份迟早会漂，而且漂了没人知道）⇒ 而其中一条路坏了，
另一条会立刻发现它。

★ 失败模式分级 ★
  0  OK           全部成立
  1  BROKEN       有一条对不上（打印两边的实际值）
  2  NOT MEASURED 某一层没抽到东西 —— **不是「没问题」，是「没量到」**

用法：
  python -B scripts/check-compression-metric-readers.py
  python -B scripts/check-compression-metric-readers.py --reverse
退出码：0 / 1 / 2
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

COLLECTOR = "aethercode/aethercode-core/src/main/java/org/aethercode/core/metrics/MetricsCollector.java"
SURFACE = "public-surface.json"
TUI_LEAF = "aethercode-tui/src/compressionMetrics.ts"
DESKTOP_TYPES = "aethercode-desktop/src/lib/methods.ts"
DESKTOP_PANEL = "aethercode-desktop/src/components/TokenUsage.tsx"

# ★ 推导 A：字段声明的 javadoc 里带这些轮次标记 ★
# ★ R469 加了 "R469" ★ 记忆侧自己的保真量具（memoryFidelityProbes /
#   lastMemoryFidelityScore）是这一轮加的，它的字段注释带着 R469 标记 ⇒
#   它属于这个家族 ⇒ 它也必须有一个读者。
MARKERS = ("R718", "R719", "R419q", "R420r", "R469")

# ★ 推导 B：这些递增方法累加的字段 ★
INC_PREFIXES = ("incL1", "incL2", "incL3", "incL4", "incL5",
                "incCompact", "incAnchor", "incMemory", "incFidelity")


def published_keys(code: str):
    """The keys the snapshot() body publishes (constants resolved)."""
    m = re.search(r"public\s+Map<String,\s*Object>\s+snapshot\s*\(", code)
    if not m:
        return None
    i = code.index("{", m.end() - 1)
    depth = 0
    j = i
    while j < len(code):
        c = code[j]
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0:
                break
        j += 1
    body = code[i:j]
    consts = {m2.group(1): m2.group(2)
              for m2 in re.finditer(r'\bString\s+([A-Z][A-Z0-9_]*)\s*=\s*"([^"]*)"', code)}
    out = set()
    for m2 in re.finditer(r'put\(\s*([A-Za-z_"][^,)]*?)\s*,', body):
        a = m2.group(1).strip()
        if a.startswith('"'):
            out.add(a[1:-1])
        elif a in consts:
            out.add(consts[a])
    return out


def family_by_marker(code: str):
    """Derivation A: the fields whose declaration carries a round marker."""
    out = set()
    for m in re.finditer(r"private final AtomicLong (\w+)\s*=", code):
        name = m.group(1)
        head = code[:m.start()]
        jd = head.rfind("/**")
        if jd == -1:
            continue
        close = head.find("*/", jd)
        if close == -1 or close < head.rfind("*/", 0, jd):
            continue
        marker = head[jd:close]
        if any(x in marker for x in MARKERS):
            out.add(name)
    return out


def family_by_inc(code: str):
    """Derivation B: the fields the compression inc* methods bump.

    ★ THE BODY IS FOUND BY BRACE MATCHING ★ a regex that stops at the
    next newline-indented closing brace is swallowed by a ONE-LINER
    method (public void incToolRetry() { ...; }) -- its body then runs on
    into the NEXT method, so that method's fields get attributed to the
    wrong owner.  That is how this route first reported
    "idleTurnsDetected" as a compression counter.
    """
    out = set()
    for m in re.finditer(r"public\s+void\s+(inc[A-Za-z0-9_]*)\s*\([^)]*\)\s*\{", code):
        name = m.group(1)
        if not any(name.startswith(p) for p in INC_PREFIXES):
            continue
        i = code.index("{", m.end() - 1)
        depth = 0
        j = i
        while j < len(code):
            if code[j] == "{":
                depth += 1
            elif code[j] == "}":
                depth -= 1
                if depth == 0:
                    break
            j += 1
        body = code[i:j]
        for f in re.finditer(r"\b(\w+)\s*\.\s*(?:incrementAndGet|addAndGet|set)\s*\(", body):
            out.add(f.group(1))
    return out


def tui_leaf_keys(code: str):
    """The wire keys the TUI leaf module reads (its COMPRESSION_KEYS list)."""
    m = re.search(r"export const COMPRESSION_KEYS\s*=\s*\[(.*?)\]\s*as const", code, re.S)
    if not m:
        return None
    return set(re.findall(r'"([^"]+)"', m.group(1)))


def run_checks(root: Path):
    """Returns ``(checked, problems)``."""
    cpath = root / COLLECTOR
    if not cpath.exists():
        return 0, ["NOT MEASURED: the collector is missing: %s" % cpath]
    code = cpath.read_text(encoding="utf-8", errors="replace")

    published = published_keys(code)
    if published is None:
        return 0, ["NOT MEASURED: the snapshot's published keys could not be extracted"]

    fam_a = family_by_marker(code)
    fam_b = family_by_inc(code)
    if not fam_a or not fam_b:
        return 0, ["NOT MEASURED: the compression family could not be derived "
                   "(marker route: %d key(s), inc route: %d key(s))"
                   % (len(fam_a), len(fam_b))]

    problems = []
    checked = 0

    # -- ① the two derivations must agree --------------------------------
    if fam_a != fam_b:
        only_a = sorted(fam_a - fam_b)
        only_b = sorted(fam_b - fam_a)
        problems.append("the two derivations of the compression family disagree "
                        "(marker route: %d key(s), inc route: %d key(s)) -- "
                        "marker-only: %s; inc-only: %s"
                        % (len(fam_a), len(fam_b),
                           ", ".join(only_a) or "-", ", ".join(only_b) or "-"))
    else:
        checked += 1

    family = fam_a & fam_b

    # -- ② the family is a subset of the published keys -------------------
    extra = sorted(family - published)
    if extra:
        problems.append("%d member(s) of the compression family are NOT published "
                        "by the snapshot (%s) -- the family must be published keys, "
                        "or a renderer would wait for a number that never comes"
                        % (len(extra), ", ".join(extra)))
    else:
        checked += 1

    # -- ③ the manifest registers every member ---------------------------
    mpath = root / SURFACE
    if not mpath.exists():
        problems.append("NOT MEASURED: the manifest is missing: %s" % mpath)
    else:
        try:
            man = json.loads(mpath.read_text(encoding="utf-8"))
        except ValueError as exc:
            problems.append("NOT MEASURED: the manifest does not parse: %s" % exc)
        else:
            cat = man.get("categories") or {}
            registered = set(cat.get("metrics_snapshot_keys") or [])
            registered |= set(cat.get("metrics_fidelity_probe_keys") or [])
            # ★ R469: THE THIRD GAUGE CATEGORY ★ the memory side's own
            #   compression-fidelity gauges are ruled out of
            #   `metrics_snapshot_keys` (they are the compression policy's
            #   own gauges, like the session-side pair) and live in their
            #   own category — so a manifest that only unions the first
            #   two would say this family is unregistered.
            registered |= set(cat.get("metrics_memory_fidelity_keys") or [])
            missing = sorted(family - registered)
            if missing:
                problems.append("%d member(s) of the compression family are NOT in "
                                "the public-surface manifest (%s) -- a downstream "
                                "document quoting the surface would not see them"
                                % (len(missing), ", ".join(missing)))
            else:
                checked += 1

    # -- ④ the TUI leaf reads every member -------------------------------
    lpath = root / TUI_LEAF
    if not lpath.exists():
        problems.append("NOT MEASURED: the TUI leaf module is missing: %s" % lpath)
    else:
        leaf = tui_leaf_keys(lpath.read_text(encoding="utf-8", errors="replace"))
        if leaf is None:
            problems.append("NOT MEASURED: the TUI leaf module's COMPRESSION_KEYS "
                            "list could not be read")
        else:
            unread = sorted(family - leaf)
            if unread:
                problems.append("%d published compression counter(s) have NO reader "
                                "in the TUI (%s) -- a counter nobody reads is a number "
                                "nobody can act on"
                                % (len(unread), ", ".join(unread)))
            else:
                checked += 1

            # -- ⑤ the TUI leaf reads NOTHING outside the family ----------
            strays = sorted(leaf - family)
            if strays:
                problems.append("the TUI leaf module reads %d key(s) that are not "
                                "compression counters (%s) -- the module's list is "
                                "its contract, and a stray key means the list and the "
                                "daemon have drifted apart"
                                % (len(strays), ", ".join(strays)))
            else:
                checked += 1

    # -- ⑥ the desktop declares and draws every member -------------------
    tpath = root / DESKTOP_TYPES
    dpath = root / DESKTOP_PANEL
    if not tpath.exists() or not dpath.exists():
        problems.append("NOT MEASURED: the desktop sources are missing")
    else:
        types = tpath.read_text(encoding="utf-8", errors="replace")
        panel = dpath.read_text(encoding="utf-8", errors="replace")
        undeclared = sorted(k for k in family
                            if not re.search(r"\b%s\?:\s*number;" % re.escape(k), types))
        if undeclared:
            problems.append("%d compression key(s) are not declared in the desktop's "
                            "MetricsSnapshot type (%s) -- the type is the wire shape, "
                            "and a key it does not declare cannot be read"
                            % (len(undeclared), ", ".join(undeclared)))
        else:
            checked += 1
        undrawn = sorted(k for k in family if ("metrics?.%s" % k) not in panel)
        if undrawn:
            problems.append("%d compression key(s) are declared but never drawn by "
                            "the desktop panel (%s) -- a declaration nobody reads is "
                            "the same defect one level down"
                            % (len(undrawn), ", ".join(undrawn)))
        else:
            checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    # ★ the mutation must hit the invariant it claims to test ★
    ("1. a published compression counter loses its reader (TUI)",
     TUI_LEAF,
     '  "l4Dropped",\n',
     '',
     "have NO reader"),
    ("2. the TUI leaf reads a key that is not a compression counter",
     TUI_LEAF,
     '"l1Offloads",',
     '"l1Offloads",\n  "turnsStarted",',
     "not compression counters"),
    ("3. the two derivations disagree (a marker is dropped)",
     COLLECTOR,
     "/** R718-L1: how many tool results were offloaded to disk and",
     "/** how many tool results were offloaded to disk and",
     "the two derivations of the compression family disagree"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    originals = {}
    for _label, rel, _o, _n, _e in REVERSE_MUTATIONS:
        p = root / rel
        originals[rel] = p.read_bytes()

    missed = []
    try:
        for label, rel, old, new, expect in REVERSE_MUTATIONS:
            p = root / rel
            text = originals[rel].decode("utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in %s"
                      % (label, rel))
                missed.append(label)
                continue
            p.write_bytes(text.replace(old, new, 1).encode("utf-8"))
            _checked, problems = run_checks(root)
            if not problems:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(expect in pr for pr in problems):
                print("  X %-52s -> caught, but for the WRONG reason (%s) -- the "
                      "mutation was not measured" % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:100]))
            p.write_bytes(originals[rel])
    finally:
        for rel, data in originals.items():
            (root / rel).write_bytes(data)

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))" % len(REVERSE_MUTATIONS))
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
    print("OK: every published compression counter has a reader, and the reader "
          "reads nothing else.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
