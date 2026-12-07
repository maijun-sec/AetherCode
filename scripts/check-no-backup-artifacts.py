#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：仓里不许有 tracked 的备份件。

★ WHY THIS GATE EXISTS ★ R453 在 TUI 的组件层删掉五个「上一代」的组件时，
量到了一件不相干的事：`aethercode-desktop/src/store/toolCountBump.test.ts.r97i-bak`
**是一个被跟踪的备份文件**，而它是那条守卫**唯一的拷贝**：

  * vitest 只收「文件名以 `.test.ts` / `.spec.ts` 结尾」的文件 ⇒
    `toolCountBump.test.ts.r97i-bak` **从来就没有被跑过**；
  * 它就算跑，也会因为 store 里没有 `__test_handleStreamEvent` 这个缝而
    退化成「断言 `typeof store === "object"`」⇒ **它测不出任何东西**；
  * 它断言的 `counters` 形状（`file / shell / search / agent / total`）是
    更早一轮的 ⇒ 它**连编译都过不了**。

⇒ 一条守卫悄悄失效了很久，而仓里没有任何东西会告诉你这件事。

★ 为什么这是「一份真相只能有一份拷贝」的另一面 ★ 那条守卫的**内容**是
「`tool_use_start` 会把每个查询的计数器 +1」—— 这条行为**今天仍然活着**
（`store/index.ts` 的 `tool_use_start` 分支）。所以正确的修法不是删掉那份
备份件了事，而是**把守卫补成一个活的测试**（R453 就是这么做的：
`aethercode-desktop/src/store/toolCountBump.test.ts`）。

★ 这道门禁量的是「提交面」 ★ 它读的是 `git ls-files` —— 也就是**会被提交的
那些文件**。工作区里没被跟踪的备份件不进版本库，不归它管（但它们同样不该
留在工作区里）。

★ 失败模式分级 ★
  0  OK           提交面里没有备份件
  1  BROKEN       提交面里有备份件（逐个点名）
  2  NOT MEASURED 读不到提交面 —— **不是「没问题」，是「没量到」**

用法：
  python -B scripts/check-no-backup-artifacts.py
  python -B scripts/check-no-backup-artifacts.py --reverse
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
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

# ---------------------------------------------------------------- the rule

# ★ 判据是「文件名以备份后缀结尾」，不是「文件名里出现 backup」 ★
#   `WorkspaceBackup.java` 是产品代码（工作区备份），不是备份件；
#   `patch_r85_store_mojibake.py` 里的 "mojibake" 也不是后缀。
BACKUP_SUFFIXES = (
    ".bak",
    "-bak",
    ".backup",
    ".orig",
    ".rej",
    ".old",
    ".save",
    ".swp",
    ".swo",
    ".tmp",
    ".temp",
    "~",
)

_SUFFIX_RE = re.compile(
    r"(?:%s)$" % "|".join(re.escape(s) for s in BACKUP_SUFFIXES), re.IGNORECASE
)


def backup_offenders(paths):
    """The tracked paths whose NAME ends with a backup suffix.

    <p>Only the basename counts: a directory called `old/` is not a
    backup artefact, and `a/b/c.bak` is.

    @param {list[str]} paths the tracked paths
    @returns {list[str]} the offenders, in the order they were given
    """
    out = []
    for p in paths:
        name = p.replace("\\", "/").rsplit("/", 1)[-1]
        if _SUFFIX_RE.search(name):
            out.append(p)
    return out


# ---------------------------------------------------------------- measuring


def tracked_paths(root: Path):
    """The tracked paths, or None when the tree could not be read."""
    try:
        r = subprocess.run(
            ["git", "-C", str(root), "ls-files"],
            capture_output=True,
        )
    except OSError:
        return None
    if r.returncode != 0:
        return None
    text = r.stdout.decode("utf-8", "replace")
    if not text.strip():
        return None
    return [line for line in text.split("\n") if line.strip()]


def check(root: Path):
    problems = []
    paths = tracked_paths(root)
    if paths is None:
        problems.append("NOT MEASURED: the tracked file list could not be read "
                        "(`git ls-files` failed or returned nothing)")
        return 0, problems

    offenders = backup_offenders(paths)
    if offenders:
        problems.append("%d tracked file(s) look like BACKUP ARTEFACTS (%s) -- a "
                        "backup file in the repository is a file nobody runs, and "
                        "if it holds a guard, that guard is dead"
                        % (len(offenders), ", ".join(offenders)))
    return len(paths), problems


# ---------------------------------------------------------------- self-test

SELF_TEST_CASES = [
    # (path, is an offender)
    ("aethercode-desktop/src/store/toolCountBump.test.ts.r97i-bak", True),
    ("aethercode-tui/src/tui.tsx.bak", True),
    ("aethercode-core/src/main/java/org/aethercode/core/Foo.java.orig", True),
    ("patch.rej", True),
    ("notes.old", True),
    ("backup.save", True),
    ("x.swp", True),
    ("scratch.tmp", True),
    ("notes~", True),
    # --- the ones that must NOT be flagged -----------------------------
    ("aethercode/aethercode-core/src/main/java/org/aethercode/core/fs/"
     "WorkspaceBackup.java", False),
    ("scripts/patch_r85_store_mojibake.py", False),
    ("doc/tech-docs/backup-policy.md", False),
    ("aethercode-tui/src/old/Thing.tsx", False),
    ("aethercode-desktop/src/store/toolCountBump.test.ts", False),
]


def self_test():
    failures = []
    for path, expected in SELF_TEST_CASES:
        got = bool(backup_offenders([path]))
        if got != expected:
            failures.append("%s -> expected offender=%s, got %s"
                            % (path, expected, got))
    # ★ the classifier must be a SUFFIX test, not a substring test ★
    for path in ("aethercode-desktop/src/store/backup.test.ts",
                 "doc/backup.md"):
        if backup_offenders([path]):
            failures.append("%s -> a name that merely CONTAINS 'backup' must not "
                            "be an offender" % path)
    return failures


# ---------------------------------------------------------------- reverse

# ★ the probe uses the `-bak` form on purpose ★
#   `.gitignore` already ignores `*.bak`, so a probe with that suffix
#   cannot even be staged -- which is exactly why the REAL artefact
#   slipped through: it is named `...r97i-bak`, and `*.bak` does not
#   match that form.
REVERSE_NAME = "scripts/.r453-reverse-probe-bak"


def run_reverse(root: Path):
    print("reverse check: a tracked backup artefact must turn the gate RED")
    print()

    probe = root / REVERSE_NAME
    if probe.exists():
        probe.unlink()

    failures = []
    try:
        # the BASELINE: the offenders the tree already has.  The probe must
        # ADD exactly one and change nothing else.
        base_paths = tracked_paths(root)
        if base_paths is None:
            return ["NOT MEASURED: the tracked list could not be read"]
        baseline = set(backup_offenders(base_paths))

        # the probe has to EXIST before it can be staged
        probe.write_text("# R453 reverse probe -- a backup artefact on purpose\n",
                         encoding="utf-8")
        # put the probe into the INDEX (intent-to-add) -- that is what makes
        # it part of the commit surface the gate measures.  `-f` because
        # `.gitignore` now ignores the `-bak` form too: the probe has to
        # get past that rule to prove the GATE still catches it.
        add = subprocess.run(
            ["git", "-C", str(root), "add", "-N", "-f", "--", REVERSE_NAME],
            capture_output=True,
        )
        if add.returncode != 0:
            return ["could not stage the probe: %s"
                    % add.stderr.decode("utf-8", "replace").strip()]

        # --- the gate's OWN measurement path -----------------------------
        paths = tracked_paths(root)
        if paths is None:
            failures.append("NOT MEASURED: the tracked list could not be read "
                            "with the probe staged")
        else:
            offenders = set(backup_offenders(paths))
            if REVERSE_NAME not in offenders:
                failures.append("a tracked backup artefact did NOT turn the gate RED "
                                "(measured %d offender(s))" % len(offenders))
            else:
                print("   OK: the staged probe was reported (%d offender(s))"
                      % len(offenders))

            # --- and nothing ELSE may have moved -------------------------
            rest = offenders - {REVERSE_NAME}
            if rest != baseline:
                failures.append("the probe changed the offender set in a way the "
                                "probe does not explain: before %s, after %s"
                                % (sorted(baseline), sorted(rest)))
            else:
                print("   OK: the probe was the ONLY thing that changed")
    finally:
        reset = subprocess.run(
            ["git", "-C", str(root), "reset", "--", REVERSE_NAME],
            capture_output=True,
        )
        if probe.exists():
            probe.unlink()
        if reset.returncode != 0:
            failures.append("could not unstage the probe: %s"
                            % reset.stderr.decode("utf-8", "replace").strip())
        else:
            print("   OK: the probe is out of the index again")

    return failures


# ---------------------------------------------------------------- main


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--reverse", action="store_true",
                    help="run the reverse checks instead of the gate")
    args = ap.parse_args(argv)

    if args.reverse:
        failures = run_reverse(ROOT)
        if failures:
            for f in failures:
                print("FAIL: %s" % f)
            print()
            print("reverse checks: %d FAILED" % len(failures))
            return 1
        print()
        print("reverse checks: all passed")
        return 0

    failures = self_test()
    if failures:
        print("BROKEN: the classifier does not agree with its own cases:")
        for f in failures:
            print("   - %s" % f)
        return 1
    print("self-test: the classifier agrees with its %d hand-written case(s)"
          % len(SELF_TEST_CASES))

    checked, problems = check(ROOT)
    for p in problems:
        print(p)
    if problems:
        print()
        print("checked %d tracked file(s); %d problem(s)" % (checked, len(problems)))
        return 1 if not any(p.startswith("NOT MEASURED") for p in problems) else 2
    print("checked %d tracked file(s); no backup artefact in the commit surface"
          % checked)
    return 0


if __name__ == "__main__":
    sys.exit(main())
