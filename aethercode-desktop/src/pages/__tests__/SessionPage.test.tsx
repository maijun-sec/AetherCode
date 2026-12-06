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
import { screen, waitFor } from '@testing-library/react';
import { createFixture, flush } from '../../test/testUtils';
import { autoCleanup } from '../../test/testUtils';
import { SessionPage } from '../SessionPage';
import type { SessionDetail } from '../../rpc/types';

// One row of the daemon's `listSessions` answer.
const detail: SessionDetail = {
  id: 's-1',
  title: 'Demo session',
  cwd: '/tmp/proj',
  gitBranch: 'main',
  lastUsedAt: 1_700_000_000_000,
  sizeBytes: 12_345,
  trashedAt: 0,
  messageCount: 42,
  preview: 'the first prompt',
  lastAgentEvent: 'file_write Foo.java',
};

autoCleanup();

describe('Phase 3 / T-3-11: SessionPage', () => {
  it('shows the title, cwd and message count the daemon sends', async () => {
    const fixture = createFixture({ seed: { sessions: [detail] } });
    fixture.render(<SessionPage sessionId="s-1" />);
    await flush();
    expect((await screen.findByTestId('session-cwd'))?.textContent).toBe('/tmp/proj');
    expect(screen.getByTestId('session-messages-count').textContent).toBe('42 msg');
    await waitFor(() => {
      expect(screen.getByTestId('session-page').textContent).toContain('Demo session');
    });
  });

  it('renders the first prompt the daemon sent', async () => {
    const fixture = createFixture({ seed: { sessions: [detail] } });
    fixture.render(<SessionPage sessionId="s-1" />);
    await flush();
    expect((await screen.findByTestId('session-preview')).textContent).toBe('the first prompt');
  });

  it('does not draw the fields the daemon never sends', async () => {
    const fixture = createFixture({ seed: { sessions: [detail] } });
    fixture.render(<SessionPage sessionId="s-1" />);
    await flush();
    await screen.findByTestId('session-cwd');
    expect(screen.queryByTestId('session-model')).toBeNull();
    expect(screen.queryByTestId('session-state')).toBeNull();
    expect(screen.queryByTestId('session-messages')).toBeNull();
  });

  it('shows a loading state when the session list is in flight', () => {
    const fixture = createFixture({ seed: { sessions: [detail] } });
    fixture.render(<SessionPage sessionId="s-1" />);
    expect(screen.getByTestId('session-loading')).toBeDefined();
  });

  it('shows the error state when the session id is unknown', async () => {
    const fixture = createFixture({ seed: { sessions: [] } });
    fixture.render(<SessionPage sessionId="missing" />);
    await flush();
    expect(await screen.findByTestId('session-error')).toBeDefined();
  });

  it('renders an empty-state when the daemon sent no preview', async () => {
    const empty = { ...detail, preview: '' };
    const fixture = createFixture({ seed: { sessions: [empty] } });
    fixture.render(<SessionPage sessionId="s-1" />);
    await flush();
    expect(await screen.findByTestId('session-no-messages')).toBeDefined();
  });

  it('onClose handler fires when the close button is clicked', async () => {
    const fixture = createFixture({ seed: { sessions: [detail] } });
    let closed = false;
    fixture.render(<SessionPage sessionId="s-1" onClose={() => { closed = true; }} />);
    await flush();
    screen.getByTestId('session-close').click();
    expect(closed).toBe(true);
  });
});
