// Copyright (c) 2026 maijun
//
// Permission is hereby granted, free of charge, to any person obtaining a copy
// of this software and associated documentation files (the "Software"), to deal
// in the Software without restriction, including without limitation the rights
// to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
// copies of the Software, and to permit persons to whom the Software is
// furnished to do so, subject to the following conditions:
//
// The above copyright notice and this permission notice shall be included in all
// copies or substantial portions of the Software.
//
// THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
// IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
// FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
// AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
// LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
// OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
// SOFTWARE.

/**
 * How a skill gets INSTALLED — one copy of the recipe.
 *
 * ★ WHY A MODULE ★ two surfaces offer the install: the `/skill add`
 * slash command and the Skills tab of the right panel. When each built
 * its own target path and its own copy of the "how do I install this"
 * text, they drifted — and the drift is invisible until a user follows
 * the WRONG path and the skill never shows up (that is exactly what
 * happened once: the command still pointed at the pre-R210
 * `~/.minimax/skills/` while the daemon read `~/.aethercode/skills/`).
 *
 * ★ WHAT THE DAEMON ACTUALLY READS ★ the skill registry's two roots
 * are `~/.aethercode/skills/<name>/SKILL.md` (user) and
 * `<cwd>/.aethercode/skills/<name>/SKILL.md` (project). The target
 * paths below MUST agree with those roots — a plan that installs into
 * a directory the registry never reads produces a skill that is
 * installed and invisible.
 *
 * ★ WHY A COPY-PASTEABLE COMMAND ★ the renderer cannot clone: the
 * desktop's command surface cannot run `git clone` for the user (the
 * shell plugin is allowed in the Tauri capabilities but the renderer
 * has never used it, and silently starting to shell out to user-
 * supplied URLs is a decision this round does not make). So the plan is
 * a command the user runs in their own terminal — which is also the
 * only way the user keeps control of what gets executed.
 */

export type SkillScope = 'user' | 'project';

export interface SkillInstallPlan {
  /** what the user pasted. */
  source: string;
  /** is it a git URL (clone) or a local path (copy)? */
  isUrl: boolean;
  /** the skill's directory name, derived from the source. */
  name: string;
  scope: SkillScope;
  /** the directory the skill lands in (the registry reads it). */
  target: string;
  /** the copy-pasteable lines. */
  commands: string[];
  /** the note under the commands. */
  note: string;
}

/** is this a git URL rather than a local path? */
export function isSkillUrl(source: string): boolean {
  return /^(https?|git|ssh):\/\//.test(source) || source.endsWith('.git');
}

/**
 * the skill's directory name, derived from the source.
 *
 * a git URL: the last path segment, minus a trailing `.git`;
 * a local path: the last segment.
 */
export function deriveSkillName(source: string): string {
  const trimmed = source.trim().replace(/\.git$/, '');
  const seg = trimmed.split(/[\\/]/).filter(Boolean).pop() ?? 'new-skill';
  return seg || 'new-skill';
}

/**
 * the plan for installing `source` into `scope`.
 *
 * @param cwd the project's working directory — the project scope's root
 *        is relative to it. Null means "no project yet", and the
 *        project scope then falls back to the user scope (there is
 *        nowhere to put a project skill).
 */
export function planSkillInstall(
  source: string,
  scope: SkillScope,
  cwd?: string | null,
): SkillInstallPlan {
  const src = source.trim();
  const url = isSkillUrl(src);
  const name = deriveSkillName(src);
  const effectiveScope: SkillScope = scope === 'project' && !cwd ? 'user' : scope;
  const target = effectiveScope === 'project'
    ? `${cwd!.replace(/[\\/]+$/, '')}/.aethercode/skills/${name}`
    : `~/.aethercode/skills/${name}`;
  const commands = url
    ? [`git clone ${src} ${target}`]
    : [
      '# 在 PowerShell:',
      `Copy-Item -Path "${src}" -Destination "${target}" -Recurse -Force`,
      '# 或在 Git Bash:',
      `cp -r "${src}" "${target}"`,
    ];
  const note = [
    effectiveScope === 'project'
      ? `装到 project 层（${target}）—— 只有这个项目看得到它。`
      : '装到 user 层（所有项目都看得到它）。',
    '装完后重新扫描（Skills 页的 ↻ 按钮；守护进程每 10 秒也会自动扫一次），',
    '新 skill 会在下一个 session 的 <available_skills> 里出现。',
    '用 /skill-refiner 调优, 用 /skill-creator 写新 skill。',
  ].join('\n');
  return {
    source: src,
    isUrl: url,
    name,
    scope: effectiveScope,
    target,
    commands,
    note,
  };
}

/** the plan as the text block the user copies. */
export function renderSkillInstallPlan(plan: SkillInstallPlan): string {
  return [
    `把 skill 装到 ${plan.scope} 目录:`,
    '',
    ...plan.commands,
    '',
    plan.note,
  ].join('\n');
}
