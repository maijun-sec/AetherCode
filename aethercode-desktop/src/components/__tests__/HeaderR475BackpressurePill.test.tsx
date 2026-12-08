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
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { render, screen, act, fireEvent } from '@testing-library/react';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { Header } from '../Header';
import { useStore, type EngineStatsView } from '../../store';

/**
 * R475 / B50 -- the Header's concurrency pills were styled and promised in
 * THREE places and rendered in NONE.
 *
 * THE GAP. `Header.css` carried a `.header-backpressure` rule whose comment
 * said, verbatim: "The button is clickable -> calls setConcurrencyProfile
 * ('low') so the user has a one-click "lower the concurrency" affordance".
 * The store's `requestConcurrencyProfile` javadoc said "the Header's
 * backpressure pill calls this". The SettingsPanel's comment said the pills
 * live in "the StatusBar / Header". Three places, one promise, zero render
 * sites -- so the promise was a lie told three times.
 *
 * THE DECISION. The StatusBar ALREADY shows the same state as a memory
 * badge, so a second read-only pill would only duplicate it. What the
 * StatusBar does NOT have is the ACTION -- its badge only opens Settings.
 * So the Header's pill is the one-click affordance, and the read-only
 * throttle pill was deleted along with its CSS rule (the StatusBar's badge
 * already carries that state).
 *
 * THESE TESTS. Two layers:
 *
 *   1. BEHAVIOUR: the real store + the real Header. When the daemon says
 *      the engine is backpressured, the pill is there; when it does not,
 *      the pill is NOT there; and clicking it asks for the `low` profile.
 *   2. SOURCE PINS: the invariants a refactor could break -- the Header
 *      must still call `requestConcurrencyProfile('low')`, the dead CSS
 *      rule must stay deleted, and the dead-CSS gate's allow-list must
 *      not name the rule any more (an allow-list entry that names a live
 *      rule is a second copy of the truth that expires silently).
 */

const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
})();

const headerSrc = readFileSync(join(root, 'src', 'components', 'Header.tsx'), 'utf-8');
const headerCss = readFileSync(join(root, 'src', 'components', 'Header.css'), 'utf-8');
const deadCssGate = readFileSync(
  join(root, '..', 'scripts', 'check-desktop-dead-css.py'), 'utf-8');

const stats = (over: Partial<EngineStatsView> = {}): EngineStatsView => ({
  memUsedBytes: 900 * 1024 * 1024,
  memMaxBytes: 1024 * 1024 * 1024,
  memUsedMb: 900,
  memMaxMb: 1024,
  memPct: 88,
  throttled: true,
  backpressured: false,
  queriesInFlight: 1,
  maxConcurrentQueries: 4,
  toolsInFlight: 0,
  maxConcurrentTools: 8,
  branchesInFlight: 0,
  maxConcurrentBranches: 4,
  concurrencyProfile: 'normal',
  sampledAtMs: 0,
  ...over,
});

const baseState = {
  isStreaming: false,
  isConnected: true,
  currentQuery: null,
  lastChunkTs: 0,
  streamingStartedAt: 0,
  engineState: { state: 'idle' },
  tasks: [],
  currentTaskId: null,
  connectionState: 'connected',
  lastFailedAt: null,
  lastFailedStopReason: null,
  pendingPermissions: [],
  theme: 'dark',
  cwd: null,
  engineStats: null,
} as any;

const realRequestConcurrencyProfile = useStore.getState().requestConcurrencyProfile;

beforeEach(() => {
  useStore.setState({ ...baseState });
});

afterEach(() => {
  useStore.setState({ requestConcurrencyProfile: realRequestConcurrencyProfile });
  useStore.setState({ ...baseState });
});

describe('R475 / B50 -- the Header renders the backpressure pill', () => {
  it('shows the pill when the daemon reports memory backpressure', () => {
    useStore.setState({ engineStats: stats({ backpressured: true, memPct: 91 }) });
    render(<Header onSettingsClick={() => {}} />);
    expect(screen.getByTestId('header-backpressure-pill')).toBeTruthy();
  });

  it('does NOT show the pill when there is no backpressure', () => {
    useStore.setState({ engineStats: stats({ backpressured: false }) });
    render(<Header onSettingsClick={() => {}} />);
    expect(screen.queryByTestId('header-backpressure-pill')).toBeNull();
  });

  it('does NOT show the pill when the daemon published no stats at all', () => {
    useStore.setState({ engineStats: null });
    render(<Header onSettingsClick={() => {}} />);
    expect(screen.queryByTestId('header-backpressure-pill')).toBeNull();
  });

  it('clicking the pill asks for the low concurrency profile', async () => {
    const requestConcurrencyProfile = vi.fn();
    useStore.setState({
      engineStats: stats({ backpressured: true }),
      requestConcurrencyProfile,
    } as any);
    render(<Header onSettingsClick={() => {}} />);
    await act(async () => {
      fireEvent.click(screen.getByTestId('header-backpressure-pill'));
    });
    expect(requestConcurrencyProfile).toHaveBeenCalledTimes(1);
    expect(requestConcurrencyProfile).toHaveBeenCalledWith('low');
  });
});

describe('R475 / B50 -- source pins', () => {
  it('the Header calls requestConcurrencyProfile with the low profile', () => {
    expect(headerSrc).toMatch(/requestConcurrencyProfile\(\s*'low'\s*\)/);
  });

  it('the pill is a BUTTON -- the CSS promise was a click', () => {
    expect(headerSrc).toMatch(/<button[^>]*className="header-backpressure"/);
  });

  it('the read-only throttle pill and its CSS rule are gone', () => {
    // The throttle state is already on the StatusBar's badge; a second
    // read-only pill would only duplicate it.
    expect(headerCss).not.toMatch(/\.header-throttle\b/);
    expect(headerSrc).not.toMatch(/header-throttle/);
  });

  it('the dead-CSS gate no longer allows the live rule', () => {
    // An allow-list entry that names a LIVE rule is a second copy of the
    // truth, and it expires silently -- so the entry must be gone.
    expect(deadCssGate).not.toMatch(
      /"file":\s*"aethercode-desktop\/src\/components\/Header\.css"/);
  });
});
