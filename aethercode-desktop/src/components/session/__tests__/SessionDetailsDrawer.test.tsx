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
import { describe, it, expect, beforeEach } from 'vitest';
import { screen, fireEvent } from '@testing-library/react';
import { createFixture, flush } from '../../../test/testUtils';
import { autoCleanup } from '../../../test/testUtils';
import { SessionDetailsDrawer } from '../SessionDetailsDrawer';
import type { SessionDetail } from '../../../rpc/types';

// One row of the daemon's `listSessions` answer — the ONLY shape
// the daemon has for a session.
const detail: SessionDetail = {
  id: 's-1',
  title: 'Demo',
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

describe('Phase 4.1 / T-4-04: SessionDetailsDrawer', () => {
  let fixture = createFixture({ seed: { sessions: [detail] } });

  beforeEach(() => {
    fixture = createFixture({ seed: { sessions: [detail] } });
  });

  it('renders closed when sessionId is null', () => {
    fixture.render(<SessionDetailsDrawer sessionId={null} onClose={() => {}} />);
    const drawer = screen.getByTestId('session-details-drawer');
    expect(drawer.getAttribute('data-open')).toBe('false');
  });

  it('renders the session id + cwd in copyable rows', async () => {
    fixture.render(<SessionDetailsDrawer sessionId="s-1" onClose={() => {}} />);
    await flush();
    expect((await screen.findByTestId('details-id')).textContent).toBe('s-1');
    expect(screen.getByTestId('details-cwd').textContent).toBe('/tmp/proj');
  });

  it('shows the title the daemon holds', async () => {
    fixture.render(<SessionDetailsDrawer sessionId="s-1" onClose={() => {}} />);
    await flush();
    expect((await screen.findByTestId('details-title')).textContent).toBe('Demo');
  });

  it('shows the branch when the daemon sent one', async () => {
    fixture.render(<SessionDetailsDrawer sessionId="s-1" onClose={() => {}} />);
    await flush();
    expect((await screen.findByTestId('details-branch')).textContent).toBe('main');
  });

  it('shows the message count and the transcript size', async () => {
    fixture.render(<SessionDetailsDrawer sessionId="s-1" onClose={() => {}} />);
    await flush();
    expect((await screen.findByTestId('details-message-count')).textContent).toBe('42');
    expect(screen.getByTestId('details-size').textContent).toBe('12.1 KB');
  });

  it('shows the first prompt when the daemon sent a preview', async () => {
    fixture.render(<SessionDetailsDrawer sessionId="s-1" onClose={() => {}} />);
    await flush();
    expect((await screen.findByTestId('details-preview')).textContent).toBe('the first prompt');
  });

  it('does not draw the fields the daemon never sends', async () => {
    fixture.render(<SessionDetailsDrawer sessionId="s-1" onClose={() => {}} />);
    await flush();
    await screen.findByTestId('details-id');
    // model / effort / started / parent / tokens / todos / state
    expect(screen.queryByTestId('details-model')).toBeNull();
    expect(screen.queryByTestId('details-effort')).toBeNull();
    expect(screen.queryByTestId('details-started')).toBeNull();
    expect(screen.queryByTestId('details-parent')).toBeNull();
    expect(screen.queryByTestId('details-tokens-in')).toBeNull();
    expect(screen.queryByTestId('details-todos')).toBeNull();
    expect(screen.queryByTestId('details-state')).toBeNull();
  });

  it('onClose fires when the close button is clicked', async () => {
    let closed = false;
    fixture.render(<SessionDetailsDrawer sessionId="s-1" onClose={() => { closed = true; }} />);
    await flush();
    fireEvent.click(screen.getByTestId('session-details-close'));
    expect(closed).toBe(true);
  });

  it('onOpenEvents is wired to its button', async () => {
    // ★ R432: the "Show file diffs" button is GONE ★ it dispatched
    // `aethercode:open-file-diffs` and NOTHING listened for that
    // event ⇒ the button was a no-op that looked like a feature, and
    // the product has no session-level diff view to jump to ⇒ the
    // promise is removed rather than faked.
    let eventsId: string | null = null;
    fixture.render(
      <SessionDetailsDrawer
        sessionId="s-1"
        onClose={() => {}}
        onOpenEvents={(id) => { eventsId = id; }}
      />,
    );
    await flush();
    fireEvent.click(screen.getByTestId('details-open-events'));
    expect(eventsId).toBe('s-1');
    expect(screen.queryByTestId('details-open-diffs')).toBeNull();
  });

  it('renders the error state when the session id is unknown', async () => {
    const fresh = createFixture({ seed: { sessions: [] } });
    fresh.render(<SessionDetailsDrawer sessionId="missing" onClose={() => {}} />);
    await flush();
    expect(await screen.findByTestId('session-details-error')).toBeDefined();
  });

  it('shows the last-active timestamp formatted', async () => {
    fixture.render(<SessionDetailsDrawer sessionId="s-1" onClose={() => {}} />);
    await flush();
    const last = screen.getByTestId('details-last-active').textContent;
    expect(last).toBeTruthy();
    expect(last).not.toBe('—');
  });
});
