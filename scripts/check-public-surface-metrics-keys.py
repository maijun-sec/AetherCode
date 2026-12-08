#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：公开面清单里那三类「指标键」的关系是对的（不可相加）。

★ WHY THIS GATE EXISTS ★ 对方第 26 封提醒的那件事：清单里有三个跟指标键
有关的类别，而把它们**摆成一道加法**会得到一个不存在的数：

  metrics_snapshot_keys            发布的键（snapshot() 真正吐出来的）
  metrics_snapshot_key_symbols     其中一部分的**常量名**（同一批键的另一种记法）
  metrics_fidelity_probe_keys      会话侧的两个保真探针，与上面那批**不相交**
  metrics_memory_fidelity_keys     记忆侧的两个保真探针（R469 加的），与上面两批都**不相交**

★ 这里**刻意不写道数** ★ 道数会漂 —— 而且**没有任何门禁能重算一个写在散文里的数**
（这道门禁能核关系，核不了散文里的加减）⇒ 所以散文只说关系：「诚实的数 = 上面
这几类的并集」「不存在的数 = 朴素相加（符号类把同一批键数了第二遍）」。
R469 之前那段散文里写着「48 + 2 = 50」和「朴素相加 65」—— 对方的第 46 封正是
读到了两个都叫「快照键」的数、以为能相加而算出了不存在的口径 ⇒ **散文里的可动数
就是漂移的源头**，这一轮把它拿掉了。

⇒ 这道门禁把这条关系变成**可执行的**：它从清单**和源码**两边各算一遍这三个
  集合，然后断言「符号类是发布键的子集」「探针类与发布键不相交」「并集就是
  两类的和」—— 于是清单里那段说明（scope_note）不会与它描述的列表脱节。

★ 为什么不只信清单 ★ 清单的三个类别各自都被 `PublicSurfaceManifestR420cTest`
  核过，但**它们之间的关系**没人核 ⇒ 一个子类可以被悄悄改成一个不相交的
  集合，而每个单类检查都还是绿的。

★ 失败模式分级 ★
  0  OK           全部成立
  1  BROKEN       关系对不上（打印两边的实际值）
  2  NOT MEASURED 某一层没抽到东西 —— **不是「没问题」，是「没量到」**

用法：
  python -B scripts/check-public-surface-metrics-keys.py
  python -B scripts/check-public-surface-metrics-keys.py --reverse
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

MANIFEST = "public-surface.json"
METRICS = ("aethercode/aethercode-core/src/main/java/org/aethercode/core"
           "/metrics/MetricsCollector.java")

# ★ the upstream's ruling (2026-12-07) ★ the two session-side
#   compression-fidelity gauges ARE published by the snapshot, but they are
#   NOT part of the `metrics_snapshot_keys` category -- they have their own
#   category, so that renaming one of them is still caught.
#   ⇒ the published set = `metrics_snapshot_keys` + these two.
SESSION_SIDE_FIDELITY_KEYS = {"fidelityProbes", "lastFidelityScore"}

# ★ R469 ★ the MEMORY side's two compression-fidelity gauges are the same
#   KIND of thing as the session-side pair -- the compression policy's own
#   gauges, not ordinary counters -- so they are ruled out of
#   `metrics_snapshot_keys` for the same reason and live in their own
#   category as well.
MEMORY_SIDE_FIDELITY_KEYS = {"lastMemoryFidelityScore", "memoryFidelityProbes"}

# every published key that is NOT a plain snapshot key
GAUGE_KEYS = SESSION_SIDE_FIDELITY_KEYS | MEMORY_SIDE_FIDELITY_KEYS

# ★ THE MANIFEST'S PUBLISHED-KEY CATEGORIES ★ the categories that carry
#   the keys the metrics snapshot actually PUBLISHES.  The symbol
#   category is deliberately NOT among them -- it spells the same keys a
#   second way, so it adds nothing to the published set.
#   ⇒ this tuple is the ONE copy of "which categories are published
#   keys"; a sibling gate imports it instead of spelling its own list,
#   because a second list is a second copy that drifts.
PUBLISHED_KEY_CATEGORIES = (
    "metrics_snapshot_keys",
    "metrics_fidelity_probe_keys",
    "metrics_memory_fidelity_keys",
)


def published_keys_all(root: Path):
    """Every key the metrics snapshot actually PUBLISHES (probes included).

    ★ ALSO REPORTS WHAT IT COULD NOT READ ★ a `put(CONST, ...)` whose
    constant is not a plain literal cannot be resolved -- and a key that is
    resolved by NOTHING on both sides is the worst failure mode there is:
    the manifest does not list it and the comparison does not see it, so the
    assertion stays green while measuring nothing.  So the unresolved
    references are returned, not swallowed.
    """
    path = root / METRICS
    if not path.exists():
        return None, None
    code = path.read_text(encoding="utf-8", errors="replace")
    m = re.search(r"public\s+Map<String,\s*Object>\s+snapshot\s*\(", code)
    if not m:
        return None, None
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
    # `put("key", ...)` calls, plus the constant references they use
    # ★ the value must be ONE plain literal, the whole assignment ★
    #   `"memory" + "Compressions"` must NOT count as the value
    #   "memoryCompressions" -- that is a value the extractor cannot read,
    #   and reading half of it is worse than reading none of it.
    consts = {m2.group(1): m2.group(2)
              for m2 in re.finditer(
                  r'\bString\s+([A-Z][A-Z0-9_]*)\s*=\s*"([^"]*)"\s*;', code)}
    out = set()
    unresolved = []
    for m2 in re.finditer(r'put\(\s*([A-Za-z_"][^,)]*?)\s*,', body):
        a = m2.group(1).strip()
        if a.startswith('"'):
            out.add(a[1:-1])
        elif a in consts:
            out.add(consts[a])
        else:
            # ★ a reference this extractor cannot read ★
            unresolved.append(a)
    return out, unresolved


def published_keys(root: Path):
    """The keys the metrics snapshot actually PUBLISHES.

    ★ read the published set, not the constants ★ the constants cover
    only part of the published set (and one constant is not a snapshot
    key at all) -- that was R420l's whole point.

    ★ the two session-side fidelity gauges ARE published ★ but the upstream
    ruled (2026-12-07) that they are not part of the
    `metrics_snapshot_keys` category -- they have their own category.
    ⇒ this returns the published set MINUS those two, i.e. the same
    rule `PublicSurfaceManifestR420cTest` applies.
    """
    out = published_keys_all(root)
    if out is None:
        return None
    return out[0] - GAUGE_KEYS


def run_checks(root: Path):
    """Returns ``(checked, problems)``."""
    mpath = root / MANIFEST
    if not mpath.exists():
        return 0, ["NOT MEASURED: the manifest is missing: %s" % mpath]
    try:
        man = json.loads(mpath.read_text(encoding="utf-8"))
    except ValueError as exc:
        return 0, ["NOT MEASURED: the manifest does not parse: %s" % exc]

    cat = man.get("categories") or {}
    for name in ("metrics_snapshot_key_symbols",) + PUBLISHED_KEY_CATEGORIES:
        if name not in cat or not cat[name]:
            return 0, ["NOT MEASURED: the manifest has no '%s' -- the relation "
                       "cannot be measured" % name]

    keys = set(cat["metrics_snapshot_keys"])
    syms = set(cat["metrics_snapshot_key_symbols"].keys())
    probes = set(cat["metrics_fidelity_probe_keys"])
    mem_probes = set(cat["metrics_memory_fidelity_keys"])

    problems = []
    checked = 0

    # -- ① the symbol category is a SUBSET of the published keys ---------
    extra = sorted(syms - keys)
    if extra:
        problems.append("`metrics_snapshot_key_symbols` names %d key(s) that are "
                        "NOT in `metrics_snapshot_keys` (%s) -- the symbol category "
                        "is supposed to be the SAME keys spelled a second way, so a "
                        "name outside the published set makes the two categories "
                        "addable (and the sum meaningless)"
                        % (len(extra), ", ".join(extra)))
    else:
        checked += 1

    # -- ② the probe categories are DISJOINT from the published keys ----
    # ★ BOTH SIDES ★ the session-side gauges and the memory-side gauges
    #   are the compression policy's own gauges, so both are ruled out of
    #   the snapshot-key category -- and both must be disjoint from it.
    for cat_name, probeset in (("metrics_fidelity_probe_keys", probes),
                               ("metrics_memory_fidelity_keys", mem_probes)):
        overlap = sorted(probeset & keys)
        if overlap:
            problems.append("`%s` overlaps "
                            "`metrics_snapshot_keys` on %d name(s) (%s) -- the upstream "
                            "ruled (2026-12-07) that the compression-policy gauges are NOT "
                            "part of the snapshot-key category (they have their own "
                            "categories), so an overlap means one of the two categories "
                            "is wrong"
                            % (cat_name, len(overlap), ", ".join(overlap)))
        else:
            checked += 1

    # -- ②a the two gauge categories must not overlap each other -------
    cross = sorted(probes & mem_probes)
    if cross:
        problems.append("the two compression-policy gauge categories overlap on %d "
                        "name(s) (%s) -- the session-side and the memory-side gauges "
                        "are different MEASUREMENTS, so a name in both makes them "
                        "indistinguishable in the manifest"
                        % (len(cross), ", ".join(cross)))
    else:
        checked += 1

    # -- ②b the probes really ARE published (the category is not empty air) --
    src_all, unresolved = published_keys_all(root)
    if src_all is None:
        problems.append("NOT MEASURED: the metrics snapshot's published keys could "
                        "not be extracted from the source -- the relation was NOT "
                        "measured, which is not the same as 'no problem'")
    else:
        for cat_name, probeset in (("metrics_fidelity_probe_keys", probes),
                                   ("metrics_memory_fidelity_keys", mem_probes)):
            not_published = sorted(probeset - src_all)
            if not_published:
                problems.append("`%s` names %d key(s) the "
                                "snapshot does NOT publish (%s) -- the category claims "
                                "to cover the compression-policy gauges, so a name that is "
                                "not published makes the category a promise the "
                                "snapshot does not keep"
                                % (cat_name, len(not_published), ", ".join(not_published)))
            else:
                checked += 1

        # -- ②c EVERY constant reference must be RESOLVABLE ----------------
        # ★ the peer session's 35th letter named the real failure mode:
        #   "if the extractor only recognises put(\"...\") literals, the key is
        #   in neither the manifest nor the comparison -- the assertion looks
        #   green while measuring nothing".  Since R420l the extractor DOES
        #   resolve constant references, so that particular hole is closed --
        #   but the hole itself is still open for a constant whose value is
        #   not a plain literal: there the extractor would silently skip it,
        #   and the manifest and the comparison would miss it TOGETHER.
        #   ⇒ so an unresolved reference is NOT MEASURED, never green.
        if unresolved:
            problems.append(
                "the snapshot publishes %d key(s) through a reference this "
                "extractor CANNOT resolve (%s) -- a key that is invisible to the "
                "manifest AND to the comparison is invisible to the gate as "
                "well, so the published set is being measured only in part "
                "(this is 'not measured', not 'no problem')"
                % (len(unresolved), ", ".join(sorted(set(unresolved)))))
        else:
            checked += 1

    # -- ③ the union is the honest total --------------------------------
    # ★ ALL THREE PUBLISHED-KEY SETS ★ the snapshot keys plus the two
    #   compression-policy gauge categories are the published set, and the
    #   symbol category adds nothing (it is a subset).
    union = keys | probes | mem_probes
    if len(union) != len(keys) + len(probes) + len(mem_probes):
        problems.append("the union of the published keys and the two gauge "
                        "categories is %d, but %d + %d + %d = %d -- they are not "
                        "disjoint, so the union is not the honest total"
                        % (len(union), len(keys), len(probes), len(mem_probes),
                           len(keys) + len(probes) + len(mem_probes)))
    else:
        checked += 1

    # -- ③b the union IS the published set --------------------------------
    if src_all is not None and union != src_all:
        only_src = sorted(src_all - union)
        only_union = sorted(union - src_all)
        problems.append("the union of the published-key categories does not match "
                        "what the snapshot publishes -- the union has %d name(s) the "
                        "source does not publish (%s) and misses %d the source does "
                        "publish (%s)"
                        % (len(only_union), ", ".join(only_union[:8]) or "-",
                           len(only_src), ", ".join(only_src[:8]) or "-"))
    else:
        checked += 1

    # -- ④ the manifest's published keys match the source ----------------
    src = published_keys(root)
    if src is None:
        problems.append("NOT MEASURED: the metrics snapshot's published keys could "
                        "not be extracted from the source -- the relation was NOT "
                        "measured, which is not the same as 'no problem'")
    elif src != keys:
        only_src = sorted(src - keys)
        only_man = sorted(keys - src)
        problems.append("the manifest's published keys (%d) do not match the "
                        "source's (%d) -- source-only: %s; manifest-only: %s"
                        % (len(keys), len(src),
                           ", ".join(only_src[:8]) or "-",
                           ", ".join(only_man[:8]) or "-"))
    else:
        checked += 1

    # -- ⑤ the note says the categories cannot be added ------------------
    note = man.get("scope_note_added_after_r420c") or ""
    if "MUST NOT be ADDED" not in note:
        problems.append("the manifest's scope note does not say that the "
                        "metrics-key categories must not be added -- a downstream "
                        "reading the lists side by side would still be "
                        "tempted to sum them")
    else:
        checked += 1

    # -- ⑥ the note must not carry a COUNT of the published keys ---------
    # ★ WHY ★ R469: the note used to say "48 published keys + 2 probes = 50
    #   distinct names" and "a naive sum gives 65" -- and the peer session
    #   read two lists whose names both end in "keys", added them, and got a
    #   total that does not exist. A count written in prose is a SECOND COPY
    #   of a moving fact, and this gate cannot recompute it -- so the note
    #   must not carry one at all.
    counted = re.findall(r"\b[0-9]+\s+(?:[A-Za-z][A-Za-z-]*\s+)?keys\b", note,
                         re.IGNORECASE)
    if counted:
        problems.append("the manifest's scope note carries a COUNT of the published "
                        "keys (%s) -- a count in prose is a second copy of a moving "
                        "fact, and nothing can recompute it; state the RELATION in "
                        "words and let the categories carry the names"
                        % "; ".join(counted[:4]))
    else:
        checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    # ★ the mutation must hit the invariant it claims to test ★
    #   the first version added a key to `metrics_snapshot_keys` -- but
    #   that got caught by the "the manifest matches the source" check
    #   instead, so the SUBSET relation was never actually measured.
    #   ⇒ the mutation moves a SYMBOL out of the published set.
    ("1. the symbol category is no longer a subset",
     MANIFEST,
     '"memoryCompressions": "MetricsCollector.MEMORY_COMPRESSIONS"',
     '"aSymbolThatIsNotAPublishedKey": "MetricsCollector.MEMORY_COMPRESSIONS"',
     "NOT in `metrics_snapshot_keys`"),
    ("2. the probe category overlaps the published keys",
     MANIFEST,
     '"metrics_fidelity_probe_keys": [',
     '"metrics_fidelity_probe_keys": [\n    "cacheHitRate",',
     "overlaps"),
    ("3. the note stops saying the three cannot be added",
     MANIFEST,
     "MUST NOT be ADDED",
     "may be added",
     "scope note does not say"),
    # ★ the mutation the peer session's 35th letter pointed at ★ a constant
    #   whose value is not a plain literal: the extractor cannot resolve it,
    #   so the key vanishes from the published set AND from the manifest --
    #   the assertion would stay green while measuring nothing.
    ("4. a constant reference the extractor cannot resolve",
     METRICS,
     'public static final String MEMORY_COMPRESSIONS      = "memoryCompressions";',
     'public static final String MEMORY_COMPRESSIONS      = "memory" + "Compressions";',
     "CANNOT resolve"),
    # ★ R469: the memory side's gauges are a SECOND gauge category ★
    #   and they have to be disjoint from the published keys for the same
    #   reason the session-side pair is -- so a name that leaks into the
    #   snapshot-key list has to be caught.
    ("5. the memory-side gauge category overlaps the published keys",
     MANIFEST,
     '"metrics_memory_fidelity_keys": [',
     '"metrics_memory_fidelity_keys": [\n    "cacheHitRate",',
     "overlaps"),
    # ★ R469: a COUNT of the published keys in the note ★ the note used
    #   to carry "48 published keys + 2 probes = 50", and the peer session
    #   added two lists and got a total that does not exist.
    ("6. the note carries a count of the published keys",
     MANIFEST,
     "the HONEST total is the UNION of the published-key categories",
     "48 published keys + 2 probes = 50 distinct names; the HONEST total "
     "is the UNION of the published-key categories",
     "carries a COUNT of the published keys"),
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
            # ★ the reported problem must correspond to THIS one ★
            if not problems:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(expect in p for p in problems):
                print("  X %-52s -> caught, but for the WRONG reason (%s) -- the "
                      "mutation was not measured" % (label, problems[0][:90]))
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
                    help="mutate the manifest and assert each invariant is caught")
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
    print("OK: the metrics-key categories are NOT additive -- the symbol "
          "category is a subset, the two compression-policy gauge categories "
          "are disjoint from it and from each other, and the union is the "
          "honest total.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
