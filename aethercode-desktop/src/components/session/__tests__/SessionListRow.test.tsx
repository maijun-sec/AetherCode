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

import { describe, it, expect } from 'vitest';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * Phase 4.1 (T-4-03): SessionListRow (source-level).
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', '..');
})();
function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

describe('Phase 4.1 / T-4-03: SessionListRow', () => {
  it('SessionListRow.tsx exists', () => {
    expect(existsSync(join(root, 'src/components/session/SessionListRow.tsx'))).toBe(true);
  });

  it('exports SessionListRow component', () => {
    const src = read('src/components/session/SessionListRow.tsx');
    expect(src).toMatch(/export\s+function\s+SessionListRow\b/);
  });

  it('renders a title + cwd + last-active + message count', () => {
    const src = read('src/components/session/SessionListRow.tsx');
    expect(src).toMatch(/session-list-row-title/);
    expect(src).toMatch(/session-list-row-cwd/);
    expect(src).toMatch(/session-list-row-when/);
    expect(src).toMatch(/session-list-row-messages/);
  });

  it('renders a preview line (first user message)', () => {
    const src = read('src/components/session/SessionListRow.tsx');
    expect(src).toMatch(/session-list-row-preview/);
  });

  it('R270: renders a lastAgentEvent line (recent agent activity)', () => {
    // The user wants to see what the agent was just doing,
    // not just the first user prompt. R270 adds a third
    // line "→ <tool_name> <input>|" between the meta line
    // and the (now conditional) preview line.
    const src = read('src/components/session/SessionListRow.tsx');
    expect(src).toMatch(/session-list-row-last-event/);
    expect(src).toMatch(/session\.lastAgentEvent/);
    // the arrow glyph is the visual cue
    expect(src).toMatch(/session-list-row-last-event-arrow/);
  });

  it('R270: hides the preview line when title === preview (no rename)', () => {
    // Default behaviour: title falls back to preview, so
    // showing the verbatim preview in quotes is redundant.
    // The component should only show the preview line when
    // the user has explicitly renamed the session.
    const src = read('src/components/session/SessionListRow.tsx');
    expect(src).toMatch(/session\.preview[\s\S]*?session\.title[\s\S]*?session\.preview\.trim\(\)\s*!==\s*session\.title\.trim\(\)/);
  });

  it('handles Enter / Space to select', () => {
    const src = read('src/components/session/SessionListRow.tsx');
    expect(src).toMatch(/e\.key\s*===\s*['"]Enter['"]/);
    expect(src).toMatch(/e\.key\s*===\s*['"] ['"]/);
  });

  it('hides the delete button on the current row', () => {
    const src = read('src/components/session/SessionListRow.tsx');
    expect(src).toMatch(/!isCurrent\s*&&/);
  });

  it('aria-selected tracks the current row', () => {
    const src = read('src/components/session/SessionListRow.tsx');
    expect(src).toMatch(/aria-selected/);
  });

  it('falls back to <未命名> when no title or preview (R222)', () => {
    // 历史 the fallback was "Session <id-suffix>"
    // — the user said the UUID tail was 难以辨认 (hard
    // to read) and asked for <未命名> when no prompt
    // exists. The session id is still in the row's
    // `title` attribute (browser tooltip) for power
    // users; the visible text is just <未命名>.
    const src = read('src/components/session/SessionListRow.tsx');
    expect(src).toMatch(/return\s*'\u672a\u547d\u540d'/);
  });
});
