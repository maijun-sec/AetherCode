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

import { describe, test, expect, beforeEach, vi } from 'vitest';
import { readFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * R491 - THE VERDICT-LEVEL ANSWER REACHES THE DESKTOP, IN THREE STATES.
 *
 * ★ THE GAP ★ the register's row 147: "was this turn recognised at all?"
 * had two readings, and they disagreed. The LABEL is the DOMAIN axis's
 * kind, so a turn the CAPABILITY axis recognised while the domain axis did
 * not still published the "not recognised" label - while it held the write
 * channel. The daemon now publishes its own verdict-level bit
 * (`intentRecognized`) on both carriers, and the desktop reads it.
 *
 * ★ THREE STATES, NOT TWO ★ `null` means "the daemon did not say" (an
 * older daemon, or an answer with no verdict); `false` means "the daemon
 * said no". A client that turns an absent bit into a "no" tells the user
 * "nothing was recognised" about a daemon that never spoke.
 *
 * ★ THE RULES THIS PINS ★
 *   1. the polled state fills the bit;
 *   2. the daemon's "no" is a "no";
 *   3. an ABSENT bit stays absent (an older daemon is not a "no");
 *   4. the frame carries it too (both carriers, one key);
 *   5. the header shows it - and only when the daemon said.
 */

// ★ THIS FILE LIVES ONE LEVEL DEEPER ★ src/store/__tests__/ -- so the
// package root is three levels up, not two.
const root = join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');

/** The daemon's `getState` answer.  `over` replaces any key. */
function stateAnswer(over: Record<string, unknown> = {}) {
  return {
    sessionId: 's1',
    model: 'stub',
    permissionMode: 'DEFAULT',
    intent: 'code_change',
    intentLabel: '\u4ee3\u7801\u751f\u6210',
    intentReason: 'implementation verb: create the',
    intentRecognized: true,
    profile: 'builder',
    profileLabel: '\u5199\u4ee3\u7801',
    profileOverride: null,
    profiles: [],
    ...over,
  };
}

const { invokeMock } = vi.hoisted(() => ({
  invokeMock: vi.fn(async (_cmd: string, args: any): Promise<any> => {
    const method = args?.method;
    if (method === 'getState') return stateAnswer();
    if (method === 'listSessions') return { sessions: [] };
    return {};
  }),
}));

vi.mock('@tauri-apps/api/core', () => ({
  invoke: invokeMock,
}));
vi.mock('@tauri-apps/api/event', () => ({
  listen: vi.fn(async () => () => {}),
  emit: vi.fn(),
}));

import { useStore } from '../index';

beforeEach(() => {
  invokeMock.mockClear();
  // ★ THE DEFAULT ANSWER IS PUT BACK EVERY TIME ★ one test changes it,
  //   and the next one must not inherit that change.
  invokeMock.mockImplementation(async (_cmd: string, args: any): Promise<any> => {
    const method = args?.method;
    if (method === 'getState') return stateAnswer();
    if (method === 'listSessions') return { sessions: [] };
    return {};
  });
  useStore.setState({
    messages: [],
    isStreaming: false,
    currentSessionId: 's1',
    activeRunId: null,
    notifications: [],
    notificationHistory: [],
    lastFailedPrompt: null,
    lastFailedStopReason: null,
    lastFailedAt: null,
    currentQuery: null,
    currentStepId: null,
    steps: [],
    subTasks: [],
    pendingFollowUp: null,
    currentActivity: null,
    intentKind: null,
    intentLabel: null,
    intentReason: null,
    intentRecognized: null,
    profileName: null,
    profileLabel: null,
    profileOverride: null,
    profiles: [],
    engineState: null,
  } as any);
});

describe('R491 - the verdict-level answer reaches the desktop', () => {
  test('a poll fills the bit', async () => {
    // ★ THE RELOAD CASE ★ no run_start ever arrives in this client, so
    // the polled state is the only carrier.
    await useStore.getState().refreshEngineState();
    expect(useStore.getState().intentRecognized).toBe(true);
  });

  test('the daemon says NO, and the client keeps it as a NO', async () => {
    invokeMock.mockImplementation(async (_cmd: string, args: any): Promise<any> => {
      if (args?.method === 'getState') {
        return stateAnswer({
          intent: 'uncertain',
          intentLabel: '\u672a\u8bc6\u522b',
          intentReason: 'no intent signal',
          intentRecognized: false,
          profile: 'navigator',
          profileLabel: '\u53ea\u8bfb',
        });
      }
      if (args?.method === 'listSessions') return { sessions: [] };
      return {};
    });
    await useStore.getState().refreshEngineState();
    expect(useStore.getState().intentRecognized).toBe(false);
  });

  test('an ABSENT bit stays absent -- an older daemon is not a "no"', async () => {
    // ★ THE COMPATIBILITY CASE ★ a daemon that does not know the key
    // must not be read as "it recognised nothing".
    invokeMock.mockImplementation(async (_cmd: string, args: any): Promise<any> => {
      if (args?.method === 'getState') {
        const answer = stateAnswer();
        delete (answer as Record<string, unknown>).intentRecognized;
        return answer;
      }
      if (args?.method === 'listSessions') return { sessions: [] };
      return {};
    });
    await useStore.getState().refreshEngineState();
    expect(useStore.getState().intentRecognized).toBeNull();
  });

  test('the frame carries it too -- both carriers, one key', () => {
    // The frame and the polled state are two carriers for one verdict, so
    // a client needs ONE reader for both.  The store reads the bit from
    // the frame with the SAME three-state rule.
    const src = readFileSync(join(root, 'src', 'store', 'index.ts'), 'utf-8');
    const reads = src.match(/intentRecognized[^\n]*(===|==)[^\n]*boolean/g) ?? [];
    expect(reads.length, 'the bit must be read from BOTH carriers').toBeGreaterThanOrEqual(2);
  });

  test('the header shows it -- and only when the daemon said', () => {
    const src = readFileSync(join(root, 'src', 'components', 'Header.tsx'), 'utf-8');
    expect(src).toContain('intentRecognized');
    // ★ THREE STATES IN THE HEADER TOO ★ an absent bit must not render
    // as a "no" -- the header appends the line only when the daemon said.
    expect(src).toContain('intentRecognized === null');
  });
});
