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
 * R420w: the run-control row is MOUNTED, and its state comes from the store.
 *
 * The interop post's §4.8 item 15 (third half): the Continue / Pause / Stop
 * buttons existed, were wired to the right RPC methods, had their own green
 * unit tests — and **nothing rendered them**, so the user could not find
 * them. The gate `scripts/check-desktop-rpc-surface.py` (invariant ⑦) now
 * catches that class; this file pins the parts the gate cannot see.
 */

import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { screen } from '@testing-library/react';
import { createFixture, autoCleanup } from '../../../test/testUtils';
import { useStore } from '../../../store';
import { RunControlBar } from '../RunControlBar';
import {
  deriveRunControlState,
  validRunControlActions,
} from '../../../state/runControlState';

const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', '..');
})();

const read = (rel: string) => readFileSync(join(root, rel), 'utf-8');

autoCleanup();

describe('R420w: the run-control row is mounted', () => {
  let fixture: ReturnType<typeof createFixture>;
  beforeEach(() => {
    fixture = createFixture({});
    useStore.setState({
      isStreaming: false,
      continuationStopped: false,
      lastFailedStopReason: null,
      currentSessionId: 's-1',
    } as never);
  });
  afterEach(() => {
    useStore.setState({
      isStreaming: false,
      continuationStopped: false,
      lastFailedStopReason: null,
    } as never);
  });

  it('renders the three buttons while a turn is in flight', () => {
    useStore.setState({ isStreaming: true } as never);
    fixture.render(<RunControlBar />);
    expect(screen.getByTestId('run-control-bar')).toBeDefined();
    expect(screen.getByTestId('session-control-pause')).toBeDefined();
    expect(screen.getByTestId('session-control-stop')).toBeDefined();
  });

  it('renders nothing when there is nothing to control', () => {
    fixture.render(<RunControlBar />);
    expect(screen.queryByTestId('run-control-bar')).toBeNull();
  });

  it('the row comes back when the session is paused', () => {
    useStore.setState({ continuationStopped: true } as never);
    fixture.render(<RunControlBar />);
    expect(screen.getByTestId('session-control-continue')).toBeDefined();
  });

  it('App.tsx mounts the row (the buttons must be findable)', () => {
    // ★ A SOURCE PIN, ON PURPOSE ★ the gate measures the render chain
    // from the source; this pins that the row really is in App.tsx (so
    // somebody cannot quietly move it out of the app shell).
    const app = read('src/App.tsx');
    expect(app).toMatch(/<RunControlBar\s*\/>/);
  });
});

describe('R420w: the run-control vocabulary', () => {
  it('the pause flag wins over the run in flight', () => {
    expect(
      deriveRunControlState({
        streaming: true,
        continuationStopped: true,
        failedStopReason: null,
      }),
    ).toBe('paused');
  });

  it('a running turn reads as running', () => {
    expect(
      deriveRunControlState({
        streaming: true,
        continuationStopped: false,
        failedStopReason: null,
      }),
    ).toBe('running');
  });

  it('a failed run reads as failed', () => {
    expect(
      deriveRunControlState({
        streaming: false,
        continuationStopped: false,
        failedStopReason: 'error',
      }),
    ).toBe('failed');
  });

  it('an idle session reads as unknown (nothing to control)', () => {
    expect(
      deriveRunControlState({
        streaming: false,
        continuationStopped: false,
        failedStopReason: null,
      }),
    ).toBe('unknown');
    expect(validRunControlActions('unknown').size).toBe(0);
  });

  it('the button table matches the TUI copy', () => {
    expect([...validRunControlActions('running')].sort()).toEqual(['pause', 'stop']);
    expect([...validRunControlActions('paused')].sort()).toEqual(['continue', 'stop']);
    expect([...validRunControlActions('completed')].sort()).toEqual(['continue']);
    expect([...validRunControlActions('failed')].sort()).toEqual(['continue', 'stop']);
    expect([...validRunControlActions('cancelled')].sort()).toEqual(['continue']);
  });
});

describe('R420w: the store owns the auto-continuation flag', () => {
  it('the flag exists in the store', () => {
    expect(existsSync(join(root, 'src', 'store', 'index.ts'))).toBe(true);
    const store = read('src/store/index.ts');
    expect(store).toMatch(/continuationStopped:\s*boolean/);
    expect(store).toMatch(/setContinuationStopped:\s*\(stopped:\s*boolean\)\s*=>\s*void/);
  });

  it('a cancel that reached the daemon arms the flag', () => {
    const store = read('src/store/index.ts');
    // The daemon's `cancel` disarms the auto-continuation; the local
    // mirror has to follow, or the Continue button never lights up.
    expect(store).toMatch(/continuationStopped:\s*true/);
  });

  it('a new prompt re-arms it (the daemon resets the flag in `query`)', () => {
    const store = read('src/store/index.ts');
    expect(store).toMatch(/set\(\{\s*continuationStopped:\s*false\s*\}\)/);
  });
});
