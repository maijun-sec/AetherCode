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

// @vitest-environment jsdom
import { describe, it, expect } from 'vitest';
import { screen, within } from '@testing-library/react';
import { autoCleanup, createFixture, flush } from '../../../test/testUtils';
import { AuditTrail } from '../AuditTrail';
import type { PermissionAuditEntry } from '../../../rpc/types';

autoCleanup();

// ★ THE SEED IS OLDEST FIRST ★ that is the order the daemon's trail
// holds; the answer comes back newest first.
const auditFixture: PermissionAuditEntry[] = [
  {
    ts: '2026-12-09T09:00:00Z',
    tool: 'file_read',
    actor: 'system',
    decision: 'allow',
    reason: 'no prompter installed: auto-allow',
    scope: null,
    risk: null,
    input: { file_path: 'a.txt' },
  },
  {
    ts: '2026-12-09T10:00:00Z',
    tool: 'bash',
    actor: 'user',
    decision: 'allow',
    reason: 'user approved',
    scope: 'project',
    risk: 'high',
    input: { command: 'npm install left-pad' },
  },
];

describe('R492: the permission trail, on screen', () => {
  it('lists the rows the daemon published', async () => {
    const fixture = createFixture({ seed: { auditEntries: auditFixture } });
    fixture.render(<AuditTrail />);
    await flush();

    const list = await screen.findByTestId('audit-list');
    const rows = within(list).getAllByTestId(/^audit-row-/);
    expect(rows.length).toBe(2);
    // ★ NEWEST FIRST ★ the trail's own order is append-only, which is
    // the wrong order for a reader.
    expect(rows[0].textContent).toContain('bash');
    expect(rows[1].textContent).toContain('file_read');
  });

  it('says whether the permission is standing or a one-off', async () => {
    const fixture = createFixture({ seed: { auditEntries: auditFixture } });
    fixture.render(<AuditTrail />);
    await flush();

    const list = await screen.findByTestId('audit-list');
    const rows = within(list).getAllByTestId(/^audit-row-/);
    // ★ THE SCOPE IS THE POINT ★ "allowed" and "allowed from now on in
    // this project" are two different decisions.
    expect(rows[0].textContent).toContain('project');
    expect(rows[1].textContent).toContain('one-off');
  });

  it('says the risk the call was classified as', async () => {
    const fixture = createFixture({ seed: { auditEntries: auditFixture } });
    fixture.render(<AuditTrail />);
    await flush();

    const list = await screen.findByTestId('audit-list');
    const rows = within(list).getAllByTestId(/^audit-row-/);
    expect(rows[0].textContent).toContain('high');
    // ★ NOTHING CLASSIFIED IT ★ that is not the same as "low risk".
    expect(rows[1].textContent).toContain('—');
  });

  it('says so when the daemon has no trail', async () => {
    const fixture = createFixture({ seed: {} });
    fixture.render(<AuditTrail />);
    await flush();

    // ★ AN EMPTY LIST READS AS "NOTHING HAPPENED" ★ and that is a lie
    // when the daemon simply has no trail enabled.
    expect(await screen.findByTestId('audit-empty')).toBeDefined();
  });
});
