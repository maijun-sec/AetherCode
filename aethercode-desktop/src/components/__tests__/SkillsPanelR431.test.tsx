// @vitest-environment jsdom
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
 * R431: the desktop's skill surface is REAL.
 *
 * The downstream's letter #25 named the dangling event: the Welcome
 * screen's "加载 skill" tile dispatched `aethercode:open-skills-panel`
 * and NOTHING in the tree listened for it ⇒ the click did nothing at
 * all, while the daemon served `listSkills` / `reloadSkills` /
 * `getSkillBody` and the method layer even said "the desktop's
 * SkillsPanel calls these" — there was no SkillsPanel.
 *
 * ⇒ this file pins the three things the tile's promise needs:
 *   1. the tile calls the real action (the Skills tab);
 *   2. the tab renders the daemon's list and re-scans on demand;
 *   3. the install recipe lands in a directory the registry READS.
 */

import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { screen, fireEvent } from '@testing-library/react';
import { createFixture, autoCleanup } from '../../test/testUtils';
import { useStore } from '../../store';
import { SkillsPanel } from '../SkillsPanel';
import { Welcome } from '../Welcome';
import { planSkillInstall, deriveSkillName } from '../../lib/skillInstall';

const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
})();

const read = (rel: string) => readFileSync(join(root, rel), 'utf-8');

/** every .ts/.tsx under src/ (for the "written down once" pins). */
function sourceFiles(dir: string, out: string[] = []): string[] {
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) sourceFiles(full, out);
    else if (/\.tsx?$/.test(entry)) out.push(full);
  }
  return out;
}

/**
 * strip the COMMENTS out of a TS source (strings and template literals
 * are kept).
 *
 * ★ WHY ★ a negative scan that reads comments reports things that are
 * not there: this very file's comment mentions the event name, so a
 * naive "does any file mention X" scan fails on the explanation of
 * the fix. The house rule is that a negative scan reads CODE.
 */
function stripTsComments(src: string): string {
  let out = '';
  let i = 0;
  let state: 'code' | 'line' | 'block' | 'sq' | 'dq' | 'tpl' = 'code';
  const n = src.length;
  while (i < n) {
    const c = src[i];
    const next = i + 1 < n ? src[i + 1] : '';
    if (state === 'code') {
      if (c === '/' && next === '/') { state = 'line'; out += '  '; i += 2; continue; }
      if (c === '/' && next === '*') { state = 'block'; out += '  '; i += 2; continue; }
      if (c === "'") state = 'sq';
      else if (c === '"') state = 'dq';
      else if (c === '`') state = 'tpl';
      out += c; i += 1; continue;
    }
    if (state === 'line') {
      if (c === '\n') { state = 'code'; out += c; } else out += ' ';
      i += 1; continue;
    }
    if (state === 'block') {
      if (c === '*' && next === '/') { state = 'code'; out += '  '; i += 2; continue; }
      out += c === '\n' ? '\n' : ' ';
      i += 1; continue;
    }
    out += c;
    if (c === '\\' && i + 1 < n) { out += src[i + 1]; i += 2; continue; }
    if ((state === 'sq' && c === "'") || (state === 'dq' && c === '"')
      || (state === 'tpl' && c === '`')) state = 'code';
    i += 1;
  }
  return out;
}

autoCleanup();

describe('R431: the install recipe lands where the registry reads', () => {
  it('the user scope is the user-tier root', () => {
    const plan = planSkillInstall('https://github.com/foo/bar.git', 'user');
    expect(plan.scope).toBe('user');
    expect(plan.target).toBe('~/.aethercode/skills/bar');
    expect(plan.commands[0]).toContain('git clone');
  });

  it('the project scope is the cwd-local root', () => {
    const plan = planSkillInstall('https://github.com/foo/bar.git', 'project', '/work/proj');
    expect(plan.scope).toBe('project');
    expect(plan.target).toBe('/work/proj/.aethercode/skills/bar');
  });

  it('a project scope with no project falls back to the user scope', () => {
    const plan = planSkillInstall('https://github.com/foo/bar.git', 'project', null);
    expect(plan.scope).toBe('user');
    expect(plan.target).toBe('~/.aethercode/skills/bar');
  });

  it('a local path is copied, not cloned', () => {
    const plan = planSkillInstall('C:\\src\\my-skill', 'user');
    expect(plan.isUrl).toBe(false);
    expect(plan.commands.join('\n')).toContain('Copy-Item');
    expect(plan.commands.join('\n')).toContain('cp -r');
    expect(plan.target).toBe('~/.aethercode/skills/my-skill');
  });

  it('the name comes from the source, without the .git suffix', () => {
    expect(deriveSkillName('https://github.com/foo/bar.git')).toBe('bar');
    expect(deriveSkillName('/a/b/c/thing')).toBe('thing');
  });
});

describe('R431: the Skills tab renders the daemon list', () => {
  let fixture: ReturnType<typeof createFixture>;
  beforeEach(() => {
    fixture = createFixture({});
    useStore.setState({
      skills: [
        {
          name: 'code-review',
          description: 'review a change',
          descriptionZhHans: '',
          displayName: 'Code Review',
          displayNameZhHans: '',
          source: 'user',
          lastModifiedMs: 1,
        },
      ],
      skillsRefreshedAt: Date.now(),
      cwd: '/work/proj',
    } as never);
  });
  afterEach(() => {
    useStore.setState({ skills: [], skillsRefreshedAt: 0 } as never);
  });

  it('lists the skills the daemon reported', () => {
    fixture.render(<SkillsPanel />);
    expect(screen.getByTestId('skills-panel')).toBeDefined();
    expect(screen.getByText('Code Review')).toBeDefined();
    expect(screen.getByText('code-review')).toBeDefined();
  });

  it('the install box turns a pasted URL into the right command', () => {
    fixture.render(<SkillsPanel />);
    const input = screen.getByTestId('skills-panel-install-input');
    fireEvent.change(input, { target: { value: 'https://github.com/foo/bar.git' } });
    const commands = screen.getByTestId('skills-panel-install-commands').textContent ?? '';
    expect(commands).toContain('git clone https://github.com/foo/bar.git');
    expect(commands).toContain('~/.aethercode/skills/bar');
  });

  it('the project scope points at the cwd-local root', () => {
    fixture.render(<SkillsPanel />);
    fireEvent.change(screen.getByTestId('skills-panel-install-input'), {
      target: { value: 'https://github.com/foo/bar.git' },
    });
    fireEvent.change(screen.getByTestId('skills-panel-install-scope'), {
      target: { value: 'project' },
    });
    const commands = screen.getByTestId('skills-panel-install-commands').textContent ?? '';
    expect(commands).toContain('/work/proj/.aethercode/skills/bar');
  });
});

describe('R431: the Welcome tile does something', () => {
  let fixture: ReturnType<typeof createFixture>;
  beforeEach(() => {
    fixture = createFixture({});
    useStore.setState({ cwd: '/work/proj', isConnected: true, sessions: [] } as never);
  });

  it('the tile opens the skills panel instead of firing a dead event', () => {
    let opened = 0;
    fixture.render(<Welcome onOpenSkills={() => { opened += 1; }} />);
    const tile = screen.getByTitle('加载 skill');
    fireEvent.click(tile);
    expect(opened).toBe(1);
  });

  it('no component dispatches the dangling event any more', () => {
    // the event had NO listener anywhere in the tree ⇒ it was a
    // promise with nobody on the other side.
    //
    // ★ THE SCAN READS CODE, NOT PROSE ★ the comment that explains
    // this fix NAMES the event — a naive scan would report the
    // explanation as the defect.
    const offenders = sourceFiles(join(root, 'src'))
      .filter((f) => !f.includes('__tests__') && !f.endsWith('.test.ts') && !f.endsWith('.test.tsx'))
      .filter((f) => stripTsComments(readFileSync(f, 'utf-8')).includes('aethercode:open-skills-panel'))
      .map((f) => f.slice(root.length + 1).replace(/\\/g, '/'));
    expect(offenders).toEqual([]);
  });
});

describe('R431: the tab vocabulary is written down ONCE', () => {
  it('only rightPanelTabs.ts declares the union', () => {
    const declarers = sourceFiles(join(root, 'src'))
      .filter((f) => !f.endsWith('.test.ts') && !f.endsWith('.test.tsx'))
      .filter((f) => /type\s+RightPanelTab\s*=/.test(readFileSync(f, 'utf-8')))
      .map((f) => f.slice(root.length + 1).replace(/\\/g, '/'));
    expect(declarers).toEqual(['src/state/rightPanelTabs.ts']);
  });

  it('the panel and the app both import that one module', () => {
    expect(read('src/components/RightPanel.tsx')).toMatch(/from '\.\.\/state\/rightPanelTabs'/);
    expect(read('src/App.tsx')).toMatch(/from '\.\/state\/rightPanelTabs'/);
  });

  it('the app opens the skills tab for the Welcome tile', () => {
    expect(read('src/App.tsx')).toMatch(/onOpenSkills=\{\(\) => p\.openRightPanelTab\('skills'\)\}/);
    expect(read('src/components/RightPanel.tsx')).toMatch(/right-tab-skills/);
  });
});
