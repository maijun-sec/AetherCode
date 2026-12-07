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
 * The Skills tab of the right panel — the list of skills the daemon
 * knows about, and the way to install one more.
 *
 * ★ WHY THIS PANEL EXISTS ★ the daemon SERVES the skill surface
 * (`listSkills`, `getSkillBody`, `reloadSkills`, `addSkill`) and the
 * desktop's method layer carried the wrappers, and `lib/methods.ts`
 * even said "the desktop's SkillsPanel (right panel) calls these" —
 * but there was no SkillsPanel. The Welcome screen's "加载 skill" tile
 * dispatched a custom event that NOTHING listened for, so the click
 * did nothing at all.
 *
 * ⇒ the same shape the register calls "mechanism in, data does not
 * arrive": the RPC was live, the wrapper was there, the comment
 * promised a panel, and the user's click landed on nothing.
 *
 * ★ THE DAEMON IS THE TRUTH ★ the list comes from `listSkills`
 * (metadata only — the body is fetched on demand with
 * `getSkillBody`), and the "↻" button calls `reloadSkills` so the user
 * can force a re-scan after dropping a new SKILL.md into a skill
 * root, without restarting the daemon. The panel never derives the
 * list itself.
 *
 * ★ THE INSTALL RECIPE IS SHARED ★ the box below builds the install
 * plan with `lib/skillInstall.ts` — the same builder the `/skill add`
 * slash command uses ⇒ one recipe, two surfaces. The renderer does
 * not clone anything itself; it hands the user the command (the user
 * keeps control of what gets executed).
 */

import { useEffect, useState } from 'react';
import { useStore } from '../store';
import { planSkillInstall, renderSkillInstallPlan, type SkillScope } from '../lib/skillInstall';
import './SkillsPanel.css';

export function SkillsPanel() {
  const { skills, skillsRefreshedAt, refreshSkills, reloadSkills, cwd } = useStore();
  const [reloading, setReloading] = useState(false);
  const [source, setSource] = useState('');
  const [scope, setScope] = useState<SkillScope>('user');
  const [copied, setCopied] = useState(false);

  // the panel reads the daemon's registry when it opens — the skill
  // roots change while the app is running (the user installs one).
  useEffect(() => { void refreshSkills(); }, [refreshSkills]);

  const onReload = async () => {
    setReloading(true);
    try {
      await reloadSkills();
    } finally {
      setReloading(false);
    }
  };

  const plan = source.trim() ? planSkillInstall(source, scope, cwd) : null;
  const planText = plan ? renderSkillInstallPlan(plan) : '';

  const onCopy = async () => {
    try {
      await navigator.clipboard?.writeText(planText);
      setCopied(true);
      setTimeout(() => setCopied(false), 1500);
    } catch {
      // no clipboard (or the user denied it) — the commands are on
      // screen, so the user can still select and copy them.
      setCopied(false);
    }
  };

  const stale = skillsRefreshedAt === 0;

  return (
    <div className="skills-panel" data-testid="skills-panel">
      <div className="skills-panel-header">
        <span>Skills ({skills.length})</span>
        <button
          className="skills-panel-reload"
          onClick={() => { void onReload(); }}
          disabled={reloading}
          title="Re-scan the skill roots"
          data-testid="skills-panel-reload"
        >
          {reloading ? '…' : '↻'}
        </button>
      </div>

      {/* the install box — the tile on the Welcome screen promises
          "paste a git URL or a local path, install it into the user
          or the project scope", so the tab has to be able to do that.
          The recipe comes from the shared builder (one copy). */}
      <div className="skills-panel-install">
        <input
          className="skills-panel-install-input"
          type="text"
          value={source}
          placeholder="git URL 或本地路径"
          aria-label="Skill source (git URL or local path)"
          data-testid="skills-panel-install-input"
          onChange={(e) => setSource(e.target.value)}
        />
        <select
          className="skills-panel-install-scope"
          value={scope}
          aria-label="Install scope"
          data-testid="skills-panel-install-scope"
          onChange={(e) => setScope(e.target.value as SkillScope)}
        >
          <option value="user">user</option>
          <option value="project">project</option>
        </select>
        {plan ? (
          <>
            <pre className="skills-panel-install-commands" data-testid="skills-panel-install-commands">
              {planText}
            </pre>
            <button
              className="skills-panel-install-copy"
              onClick={() => { void onCopy(); }}
              data-testid="skills-panel-install-copy"
            >
              {copied ? '已复制' : '复制命令'}
            </button>
          </>
        ) : null}
      </div>

      {skills.length === 0 ? (
        <div className="skills-panel-empty">
          {stale
            ? 'No skills yet. The daemon has not reported any — reload to re-scan.'
            : 'No skills installed. Drop a SKILL.md into a skill root and hit ↻.'}
        </div>
      ) : (
        <ul className="skills-panel-list">
          {skills.map((s) => (
            <li key={s.name} className="skills-panel-row">
              <div className="skills-panel-row-top">
                <div className="skills-panel-row-name">
                  {s.displayName || s.name}
                </div>
                <span className="skills-panel-row-source">{s.source}</span>
              </div>
              <div className="skills-panel-row-meta">
                <span className="skills-panel-row-id">{s.name}</span>
              </div>
              {s.description ? (
                <div className="skills-panel-row-desc">{s.description}</div>
              ) : null}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

export default SkillsPanel;
