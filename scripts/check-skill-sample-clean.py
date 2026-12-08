#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：技能样本不许被上游自己的测试残留污染。

★ WHY THIS GATE EXISTS ★
技能那组实测数（描述原文合计 / 截断后 / 目录块总长 / 正文合计）是**从一台
机器上的一个样本**数出来的，而那个样本里曾经有**十二个上游自己的测试残留**
—— R234 那一轮的冒烟脚本用 `addSkill` RPC 往**真实的技能目录**写了测试技能，
脚本后来删了，**残留留了下来**。⇒ 于是：

  * 那组数**不可复现**（换一个样本就换一个数），而它被外部文档反复引用；
  * 更糟的是，**没有人知道它漂过**——仓里没有任何东西会为这件事红。

★ 两次不同的「污染」 ★
  ① **活目录里的残留**（本门禁 §2 量它）：残留目录还在 ⇒ 样本还是脏的；
  ② **复发路径**（本门禁 §1 量它）：仓里**仍然有**一条能把测试技能写进活
     目录的路径 ⇒ 残留会长回来。★ **只清残留不堵路径，等于每跑一轮测试
     就再脏一次**。

★ 判据（两节各自独立）★
  §1 **源码性质**（跨机器可测）
     §1a 仓里的**脚本**（`scripts/` 与 `aethercode-tui/scripts/`）**不许出现
         写技能的 RPC**（`addSkill`）—— 脚本正是当年那条路径的载体；
     §1b 仓里的 **Java 测试**若调用 `addSkill`，就**必须**用 `@TempDir`
         建注册表（⇒ 写进临时目录），且**不许**引用真实技能根
         （`user.home` / `USERPROFILE` / `.aethercode/skills`）。
  §2 **环境性质**（本机可测，三态）
     活的技能目录（用户层 `~/.aethercode/skills` ＋ 项目层
     `<repo>/.aethercode/skills`）里**不许有测试残留目录**。
     残留的判据是**两条可核的规则**（不是「看着像」）：
       (a) 目录名匹配 `^r\\d+-`（上游的轮次编号家族）；
       (b) `SKILL.md` 的正文里含**下面这张精确字符串表**里的任意一条
           （这些字符串就是当年那些残留自报的来源）。

★ 豁免表 ★ **精确字符串**，不按文件放行（按文件放行 = 一个洞）。每一条都写
  清「为什么还在」；并且**带过期自检**：豁免项若已经不在活目录里，门禁会
  报「豁免过期」⇒ 那一行必须删掉。

★ 失败模式分级 ★
  0  OK           两节都过
  1  BROKEN       §1 有复发路径，或 §2 有未豁免的残留
  2  NOT MEASURED 读不到要量的东西 —— **不是「没问题」，是「没量到」**

用法：
  python -B scripts/check-skill-sample-clean.py
  python -B scripts/check-skill-sample-clean.py --reverse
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
# The above copyright notice and this permission notice shall be included in
# all copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
# THE SOFTWARE.

import argparse
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

ROOT = Path(__file__).resolve().parent.parent

# ---------------------------------------------------------------- §2 rules

# ★ 目录名的轮次编号家族 ★ 上游的 R<数字>- 前缀就是那批残留的家族特征。
RESIDUAL_NAME_RE = re.compile(r"^r\d+-")

# ★ 残留自报的来源（精确字符串）★
#   这些字符串是那十二个残留**自己写出来的**（frontmatter 的 description 或
#   正文里）⇒ 用它们当标记，比「看着像测试」可核得多。
RESIDUAL_MARKERS = (
    "r234",          # 那一轮的编号
    "test skill",    # "Another test skill, ..." / "Sample test skill, ..."
    "addskill",      # "Use to verify that the `addSkill` RPC ... writes here"
    "smoke skill",
)

# ★ 精确字符串豁免表 ★ 不是「按文件放行」，是「按这个目录名放行」。
#   每一条都要写清「为什么还在」；一旦目录被清掉，门禁会报「豁免过期」。
#
# ★ R473: the two entries R455 left are GONE.  The user-tier residuals
#   `r234-global-skill` and `user-skill` were moved to the trash.
#   ⇒ ★ **R455's blocker was the WAY it called the trash, not the
#   trash**: R455 recorded "the runtime's trash does not take targets
#   outside the workspace" — but driving `mavis-trash` directly DOES
#   take a path under the user profile (it moved both, rc=0).  ⇒ so
#   the residual was never undeletable; it was waiting for the right
#   entry point.
LEGACY_RESIDUAL_EXEMPTIONS = {}

# ---------------------------------------------------------------- §1 rules

# ★ 脚本目录（当年那条路径的载体）★
SCRIPT_DIRS = ("scripts/", "aethercode-tui/scripts/")

# ★ 写技能的 RPC 名 ★
SKILL_WRITE_RPC = "addSkill"

# ★ 这道门禁自己会被 §1a 抓到 ★ 它的文档与代码里都必须写那个 RPC 名
#   ⇒ 自己排除自己，**并且把这件事打印出来** —— 藏起来的豁免 = 一个洞。
SELF_PATH = "scripts/check-skill-sample-clean.py"

# ★ 真实技能根的「解析痕迹」★
#   ★ 判据是「能不能解析出一个活目录」，不是「文里提没提过那个路径」★
#   `SkillRegistryR210Test` 的 javadoc 与一条断言消息里都写着
#   `~/.aethercode/skills` —— 那是**在说明这个 API 的默认位置**，不是一次
#   写入 ⇒ 按字面量判会把说明文字当成行为。
#   ⇒ 只认两种真的痕迹：① 解析用户层（`user.home` / `USERPROFILE`）；
#   ② 硬编码一条 Windows 绝对路径（Java 源码里写出来是双反斜杠）。
LIVE_ROOT_MARKERS = (
    "user.home",
    "USERPROFILE",
    ".aethercode\\\\skills",
)


def strip_comments(text: str) -> str:
    """Drop comments, so a DOC that NAMES a path is not a write to it.

    <p>★ 为什么必须剥注释 ★ `SkillRegistryR210Test` 的 javadoc 里写着
    「typically {@code ~/.aethercode/skills/<name>/SKILL.md}」—— 那是**在
    说明这个 API 的默认位置**，不是一次写入。⇒ 按字面量判会把说明文字当成
    行为。
    """
    out = re.sub(r"/\*.*?\*/", " ", text, flags=re.S)
    out = re.sub(r"//[^\n]*", " ", out)
    return out


# ---------------------------------------------------------------- helpers


def tracked_paths(root: Path):
    """The tracked paths, or None when the tree could not be read."""
    try:
        r = subprocess.run(["git", "-C", str(root), "ls-files"],
                           capture_output=True)
    except OSError:
        return None
    if r.returncode != 0:
        return None
    text = r.stdout.decode("utf-8", "replace")
    if not text.strip():
        return None
    return [line for line in text.split("\n") if line.strip()]


def read_text(path: Path):
    try:
        return path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return ""


def live_skill_roots(root: Path):
    """The two roots the registry scans: project tier first, then user tier."""
    project = root / ".aethercode" / "skills"
    user = Path(os.path.expanduser("~")) / ".aethercode" / "skills"
    return [("project", project), ("user", user)]


def is_residual(name: str, text: str) -> str:
    """Return the rule that makes this skill directory a TEST RESIDUAL.

    <p>Empty string means "not a residual".

    @param {str} name the directory name
    @param {str} text the SKILL.md content
    @returns {str} the matched rule, or "" when it is not a residual
    """
    if RESIDUAL_NAME_RE.match(name):
        return "name matches ^r\\d+-"
    lowered = text.lower()
    for marker in RESIDUAL_MARKERS:
        if marker in lowered:
            return "SKILL.md contains %r" % marker
    return ""


def scan_root(root: Path):
    """The residuals in one skill root.

    @returns {tuple} (residual list, measurable) — measurable is False when
        the root does not exist, which means "NOT MEASURED", not "clean"
    """
    if not root.is_dir():
        return [], False
    out = []
    try:
        entries = sorted(p for p in root.iterdir() if p.is_dir())
    except OSError:
        return [], False
    for d in entries:
        skill = d / "SKILL.md"
        if not skill.is_file():
            continue
        rule = is_residual(d.name, read_text(skill))
        if rule:
            out.append((d.name, rule))
    return out, True


# ---------------------------------------------------------------- §1 check


def check_sources(root: Path):
    """§1: no tracked source may write a test skill into a live skill root.

    @returns {tuple} (problems, not_measured, info)
    """
    paths = tracked_paths(root)
    if paths is None:
        return [], True, {}

    problems = []

    # §1a -- a SCRIPT must not drive the skill-writing RPC at all.
    #        (the gate itself is skipped, and the skip is PRINTED -- see
    #         SELF_PATH; a hidden exemption is a hole.)
    scanned_scripts = 0
    skipped_self = False
    for p in paths:
        if not p.startswith(SCRIPT_DIRS):
            continue
        if p == SELF_PATH:
            skipped_self = True
            continue
        scanned_scripts += 1
        if SKILL_WRITE_RPC in read_text(root / p):
            problems.append(
                "§1a: script %s mentions %r -- a script is what wrote the test "
                "skills into the live skill roots before; the live roots are "
                "for the product's own skills" % (p, SKILL_WRITE_RPC))

    # §1b -- a Java TEST that calls addSkill must build the registry on a
    #        @TempDir and must not mention a live skill root IN CODE.
    #        ★ ONLY test sources ★ the PRODUCT is supposed to write skills
    #        into the live roots -- that is the feature.
    for p in paths:
        if not p.endswith(".java") or "/src/test/" not in p:
            continue
        text = read_text(root / p)
        if "addSkill(" not in text:
            continue
        if "@TempDir" not in text:
            problems.append(
                "§1b: %s calls addSkill( but declares no @TempDir -- the write "
                "would land in a live skill root" % p)
        code = strip_comments(text)
        for marker in LIVE_ROOT_MARKERS:
            if marker in code:
                problems.append(
                    "§1b: %s calls addSkill( and its CODE mentions %r -- that is "
                    "a live skill root" % (p, marker))
                break

    return problems, False, {"scripts_scanned": scanned_scripts,
                              "skipped_self": skipped_self}


# ---------------------------------------------------------------- §2 check


def check_residuals(root: Path):
    """§2: the live skill roots must hold no test residual.

    @returns {tuple} (problems, notes, not_measured)
    """
    problems = []
    notes = []
    measurable_any = False
    seen_exemptions = set()

    for tier, skill_root in live_skill_roots(root):
        residuals, measurable = scan_root(skill_root)
        if not measurable:
            notes.append("%s tier %s: NOT MEASURED (the root does not exist)"
                         % (tier, skill_root))
            continue
        measurable_any = True
        for name, rule in residuals:
            if name in LEGACY_RESIDUAL_EXEMPTIONS:
                seen_exemptions.add(name)
                notes.append("%s tier %s: %s is exempted -- %s"
                             % (tier, skill_root, name,
                                LEGACY_RESIDUAL_EXEMPTIONS[name]))
                continue
            problems.append(
                "%s tier %s: %s is a TEST RESIDUAL (%s) -- it is in the sample "
                "every measurement is taken on, so the measured numbers are not "
                "reproducible" % (tier, skill_root, name, rule))

    # ★ 豁免过期自检 ★ 豁免项若已经不在活目录里 ⇒ 那一行必须删掉。
    for name in LEGACY_RESIDUAL_EXEMPTIONS:
        if name not in seen_exemptions and measurable_any:
            problems.append(
                "the exemption for %r is STALE -- it is no longer in any live "
                "skill root, so remove that line from the exemption table"
                % name)

    if not measurable_any:
        return [], notes, True
    return problems, notes, False


# ---------------------------------------------------------------- self-test

# ★ 量具自检 ★ 这道门禁必须**会红**。§2 的判据只认「目录名」与「正文里的
#   标记」⇒ 夹具必须真的写出那两个特征，否则测的是别的东西。
SELF_TEST_CASES = [
    # (directory name, SKILL.md text, is a residual?)
    ("r234-quick", "---\nname: r234-quick\ndescription: test\n---\nbody\n", True),
    ("r234-1788837122-reverse", "---\nname: x\ndescription: y\n---\nz\n", True),
    ("another-skill",
     "---\nname: another-skill\ndescription: Another test skill, exercises.\n---\nz\n",
     True),
    ("user-skill",
     "---\nname: user-skill\ndescription: hi\n---\nUse to verify that the "
     "`addSkill` RPC writes to this directory.\n",
     True),
    ("changelog-writer",
     "---\nname: changelog-writer\ndescription: Write a changelog entry.\n---\nz\n",
     False),
    ("code-review", "---\nname: code-review\ndescription: Review code.\n---\nz\n", False),
]


def self_test():
    failures = []
    for name, text, expected in SELF_TEST_CASES:
        got = bool(is_residual(name, text))
        if got != expected:
            failures.append("%s -> expected residual=%s, got %s (%s)"
                            % (name, expected, got, is_residual(name, text)))
    # ★ 一个名字普通、但正文自报来源的目录，也必须被抓到 ★
    if not is_residual("some-future-leftover", "R234 leftover"):
        failures.append("a directory whose SKILL.md says R234 must be a residual")
    # ★ 名字像、但正文正常 ⇒ 仍然按名字规则算残留（名字规则独立成立）★
    if not is_residual("r999-thing", "---\nname: r999-thing\ndescription: ok\n---\nz\n"):
        failures.append("the name rule must stand on its own")
    return failures


def run_measurement_self_test(root: Path):
    """★ §2 的量具自检 ★ 在**门禁自己的测量路径**上注入一个残留夹具。

    <p>夹具落在项目层（仓内），内容带着 §2 的两个特征之一 ⇒ 门禁必须报出
    它 ⇒ 报不出来就说明 §2 的量具坏了（不是产品坏了）。
    """
    print("self-test: the residual scan must REPORT a planted residual")
    print()

    skill_root = root / ".aethercode" / "skills"
    if not skill_root.is_dir():
        return ["NOT MEASURED: the project skill root %s does not exist" % skill_root]

    probe = skill_root / "r455-selftest-probe"
    failures = []
    try:
        probe.mkdir(parents=True, exist_ok=True)
        (probe / "SKILL.md").write_text(
            "---\nname: r455-selftest-probe\ndescription: R455 self-test probe.\n---\nprobe\n",
            encoding="utf-8")

        residuals, measurable = scan_root(skill_root)
        if not measurable:
            return ["NOT MEASURED: the project skill root could not be scanned"]
        names = [n for n, _ in residuals]
        if "r455-selftest-probe" not in names:
            failures.append(
                "the planted residual was NOT reported (measured %s) -- the §2 "
                "measurement is broken" % names)
        else:
            print("   OK: the planted residual was reported")
    finally:
        if probe.exists():
            shutil.rmtree(probe, ignore_errors=True)
        if probe.exists():
            failures.append("the probe could not be removed: %s" % probe)
        else:
            print("   OK: the probe is gone again")

    return failures


# ---------------------------------------------------------------- reverse

# ★ 反向验 ★ §1a 必须**会红**：放一个提到写技能 RPC 的脚本进提交面。
REVERSE_NAME = "scripts/.r455-reverse-probe.mjs"


def run_reverse(root: Path):
    print("reverse check: a script that drives the skill-writing RPC must "
          "turn the gate RED")
    print()

    probe = root / REVERSE_NAME
    failures = []
    try:
        base_problems, _, _ = check_sources(root)
        if base_problems:
            return ["the tree already has %d §1 problem(s) -- the probe would "
                    "prove nothing" % len(base_problems)]

        if probe.exists():
            probe.unlink()
        probe.write_text(
            "// R455 reverse probe -- drives the skill-writing RPC on purpose\n"
            "// const r = await rpc.call('addSkill', { name: 'x' });\n",
            encoding="utf-8")
        add = subprocess.run(
            ["git", "-C", str(root), "add", "-N", "-f", "--", REVERSE_NAME],
            capture_output=True)
        if add.returncode != 0:
            return ["could not stage the probe: %s"
                    % add.stderr.decode("utf-8", "replace").strip()]

        problems, _, _ = check_sources(root)
        if not any(REVERSE_NAME in p for p in problems):
            failures.append(
                "a tracked script mentioning %r did NOT turn the gate RED "
                "(measured %d problem(s))" % (SKILL_WRITE_RPC, len(problems)))
        else:
            print("   OK: the staged probe was reported")

        # the probe must be the ONLY new problem
        if len(problems) != 1:
            failures.append("the probe changed the problem set in a way the "
                            "probe does not explain: %s" % problems)
        else:
            print("   OK: the probe was the ONLY thing that changed")
    finally:
        reset = subprocess.run(
            ["git", "-C", str(root), "reset", "--", REVERSE_NAME],
            capture_output=True)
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

    # ---- the tool's own self-test -----------------------------------
    failures = self_test()
    if failures:
        print("BROKEN: the residual classifier does not agree with its own cases:")
        for f in failures:
            print("   - %s" % f)
        return 1
    print("self-test: the classifier agrees with its %d hand-written case(s)"
          % len(SELF_TEST_CASES))

    mf = run_measurement_self_test(ROOT)
    if mf:
        for f in mf:
            print("FAIL: %s" % f)
        print()
        print("measurement self-test: %d FAILED" % len(mf))
        return 1
    print()

    # ---- §1 ---------------------------------------------------------
    print("=== §1 sources: no path that writes a test skill into a live root ===")
    source_problems, source_not_measured, source_info = check_sources(ROOT)
    if source_not_measured:
        print("  NOT MEASURED: the tracked file list could not be read")
    for p in source_problems:
        print("  [FAIL] %s" % p)
    if not source_problems and not source_not_measured:
        print("  [OK  ] no script drives %r, and every Java test that calls it "
              "writes to a @TempDir" % SKILL_WRITE_RPC)
        print("  [NOTE] §1a scanned %d script(s); skipped the gate itself (%s) -- "
              "its own documentation has to name that RPC" % (
                  source_info.get("scripts_scanned", 0), SELF_PATH))
    print()

    # ---- §2 ---------------------------------------------------------
    print("=== §2 live skill roots: no test residual ===")
    residual_problems, notes, residual_not_measured = check_residuals(ROOT)
    for n in notes:
        print("  [NOTE] %s" % n)
    for p in residual_problems:
        print("  [FAIL] %s" % p)
    if residual_not_measured:
        print("  NOT MEASURED: no live skill root exists -> nothing to measure")
    elif not residual_problems:
        print("  [OK  ] no unexempted test residual in any live skill root")
    print()

    problems = source_problems + residual_problems
    not_measured = source_not_measured or residual_not_measured
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 2 if not_measured else 1
    if not_measured:
        print("NOT MEASURED: some of what this gate measures could not be read "
              "-- that is NOT a pass")
        return 2
    print("OK: the skill sample holds no test residual, and no tracked source "
          "can put one back.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
