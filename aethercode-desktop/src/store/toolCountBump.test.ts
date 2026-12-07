import { describe, test, expect, beforeEach, vi } from 'vitest';

/**
 * R453 -- the per-query counters must move when a tool call starts.
 *
 * ★ THE HISTORY ★ This guard used to live in
 * `toolCountBump.test.ts.r97i-bak` -- a TRACKED BACKUP FILE.  Three
 * things were wrong with that:
 *
 *   1. vitest only collects a file whose name ENDS in `.test.ts` (or
 *      `.spec.ts`), so `toolCountBump.test.ts.r97i-bak` does not match
 *      it: the guard was NOT RUN, and had not been for a long time.
 *   2. even if it had run, it drove a seam (`__test_handleStreamEvent`)
 *      the store never had, and fell back to asserting
 *      `typeof store === "object"` -- so it would have passed whether or
 *      not the counter moved.
 *   3. the shape it asserted (`counters: { file, shell, search, agent,
 *      total }`) was from an older round; the live bucket names are
 *      `thinks / fileReads / fileWrites / commands / searches / web /
 *      other`.  So it would not even have compiled.
 *
 * ⇒ a test that cannot fail is not a guard.  This one drives the REAL
 * notification path -- the same `rpc.__test_dispatchNotification` seam
 * the production WS listener uses -- and asserts the counters moved.
 */

vi.mock('@tauri-apps/api/core', () => ({
  invoke: vi.fn(async () => ({})),
}));
vi.mock('@tauri-apps/api/event', () => ({
  listen: vi.fn(async () => () => {}),
  emit: vi.fn(),
}));

import { useStore } from './index';
import { rpc } from '../lib/methods';

/** One `tool_use_start` stream event, in the wire shape the daemon sends. */
function toolUseStart(name: string) {
  rpc.__test_dispatchNotification('stream_event', {
    runId: 'run-1',
    event: { type: 'tool_use_start', id: 'tool-1', name, input: { path: 'x.txt' } },
  });
}

beforeEach(() => {
  useStore.setState({
    messages: [],
    isStreaming: true,
    currentSessionId: null,
    currentQuery: {
      id: 'q-test',
      prompt: 'test',
      startedAt: Date.now(),
      stepCount: 0,
      toolCount: 0,
    },
    currentStepId: 'step-1',
    steps: [
      {
        id: 'step-1',
        // `subTaskId` is REQUIRED on a ChatStep (`string | null`) -- the
        // store writes `null` for a step that belongs to no sub-task.
        subTaskId: null,
        startedAt: Date.now(),
        text: '',
        toolEvents: [],
        counters: {
          thinks: 0,
          fileReads: 0,
          fileWrites: 0,
          commands: 0,
          searches: 0,
          web: 0,
          other: 0,
        },
        done: false,
      },
    ],
  });
});

describe('tool_use_start -> the per-query counters', () => {
  test('the first tool call moves both counters to 1', () => {
    expect(useStore.getState().currentQuery?.stepCount).toBe(0);
    expect(useStore.getState().currentQuery?.toolCount).toBe(0);

    toolUseStart('read_file');

    const q = useStore.getState().currentQuery;
    expect(q?.stepCount).toBe(1);
    expect(q?.toolCount).toBe(1);
  });

  test('the counters KEEP counting -- two calls mean two', () => {
    toolUseStart('read_file');
    toolUseStart('read_file');

    const q = useStore.getState().currentQuery;
    expect(q?.stepCount).toBe(2);
    expect(q?.toolCount).toBe(2);
  });

  test('the step records the tool AND bumps its own bucket', () => {
    toolUseStart('read_file');

    const step = useStore.getState().steps.find((s) => s.id === 'step-1');
    expect(step?.toolEvents).toHaveLength(1);
    expect(step?.toolEvents[0]?.name).toBe('read_file');
    expect(step?.counters.fileReads).toBe(1);
  });

  test('no current query means there are no counters to move', () => {
    useStore.setState({ currentQuery: null });

    toolUseStart('read_file');

    expect(useStore.getState().currentQuery).toBeNull();
  });
});
