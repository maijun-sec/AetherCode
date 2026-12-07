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
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * Phase 5 (T-5-09): GrantsFilter.
 *
 * ★ R443: THE FILE WAS RENAMED, THE PINS STAYED ★ these cases used to live
 * in `__tests__/GrantsList.test.tsx`, which pinned TWO components: the
 * filter (alive) and `GrantsList` (a duplicate of the live settings page's
 * own list, now deleted). The half that pinned the filter moves here, where
 * the file's name says what it pins; the half that pinned the list went with
 * the list.
 *
 * ★ AND ONE PIN IS NEW ★ the filter is now rendered by the LIVE settings
 * page. A component that nothing mounts is a promise nobody keeps -- so the
 * pin now also asks: does the page render it?
 */

const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', '..');
})();
function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

describe('Phase 5 / T-5-09: GrantsFilter', () => {
  it('GrantsFilter.tsx exists', () => {
    expect(existsSync(join(root, 'src/components/permissions/GrantsFilter.tsx'))).toBe(true);
  });

  it('exports GrantsFilter component', () => {
    const src = read('src/components/permissions/GrantsFilter.tsx');
    expect(src).toMatch(/export\s+function\s+GrantsFilter\b/);
  });

  it('exports GrantsFilterValue + EMPTY_GRANTS_FILTER + isFilterActive', () => {
    const src = read('src/components/permissions/GrantsFilter.tsx');
    expect(src).toMatch(/export\s+interface\s+GrantsFilterValue\b/);
    expect(src).toMatch(/export\s+const\s+EMPTY_GRANTS_FILTER\b/);
    expect(src).toMatch(/export\s+function\s+isFilterActive\b/);
  });

  it('filters by scope + decision + category + query', () => {
    // ★ R443: the matching rule moved OUT of the dead list component and
    // into the filter module, so the rule and the control that states it
    // are one thing. The page must not carry a second copy of it.
    const src = read('src/components/permissions/GrantsFilter.tsx');
    expect(src).toMatch(/f\.scope/);
    expect(src).toMatch(/f\.decision/);
    expect(src).toMatch(/f\.category/);
    expect(src).toMatch(/f\.query/);
    expect(src).toMatch(/export\s+function\s+matchesGrantFilter\b/);
  });

  it('the live settings page renders the filter', () => {
    // The filter used to be mounted only by a component that was never
    // mounted -- so the live page listed every grant with no way to narrow
    // them down. This is the pin that keeps that from coming back.
    const src = read('src/pages/SettingsPage.tsx');
    expect(src).toMatch(/GrantsFilter/);
    expect(src).toMatch(/matchesGrantFilter/);
  });
});
