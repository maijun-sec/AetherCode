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

// SessionControl action group.
//
// Three buttons — Continue / Pause / Stop — read the task state
// from AppContext and dispatch `useTaskControl` mutations.
//
// ★ THE REAL TARGETS ★ Continue and Pause drive the session's
// auto-continuation flag (`setContinuationStopped`), and Stop calls
// the daemon's `cancel` — the same call Esc makes. The old
// `task/resume` / `task/pause` / `task/kill` names belonged to a
// task adapter the daemon never registers, so every one of these
// buttons was a no-op in production.
//
// Button enablement rules:
//   Continue — available when paused / completed / failed (lets the user
//              re-run a failed task).
//   Pause    — available when running.
//   Stop     — available when running / paused.
// When no task is selected (taskId is null), the buttons are disabled as a
// whole but remain clickable so the empty-state logic can still fire.

import { useApp } from '../../state/AppContext';
import { useTaskControl } from '../../rpc/mutations';
import './SessionControl.css';

/** The lifecycle vocabulary this control renders.
 *
 *  It is the CONTROL's own vocabulary: the daemon's task statuses
 *  are pending / running / completed / failed / killed, and the
 *  pause verb targets the session's auto-continuation flag rather
 *  than a task row. */
export type SessionControlState =
  | 'running'
  | 'paused'
  | 'completed'
  | 'failed'
  | 'cancelled'
  | 'unknown';

export interface SessionControlProps {
  /** The active task id; null when no task is selected. */
  taskId: string | null;
  /** Live task state. The store's event subscription updates this
   *  so the button enablement reacts in real time. */
  taskState?: SessionControlState;
  /** Optional override for the button labels. Defaults are
   *  Continue / Pause / Stop. */
  labels?: { continue?: string; pause?: string; stop?: string };
  /** Called after a successful control mutation. The host can
   *  hook this to scroll the transcript to the latest event. */
  onAfterControl?: (op: 'resume' | 'pause' | 'kill') => void;
}

const DEFAULT_LABELS = {
  continue: '▶ Continue',
  pause: '⏸ Pause',
  stop: '■ Stop',
};

export function SessionControl({
  taskId,
  taskState = 'unknown',
  labels,
  onAfterControl,
}: SessionControlProps) {
  const { setCurrentTaskState } = useApp();
  const control = useTaskControl();
  const text = { ...DEFAULT_LABELS, ...labels };

  const state: SessionControlState = taskState;
  const canResume = state === 'paused' || state === 'completed' || state === 'failed';
  const canPause = state === 'running';
  const canStop = state === 'running' || state === 'paused';

  const run = (op: 'resume' | 'pause' | 'kill') => {
    if (!taskId) return;
    control.mutate(
      { op },
      {
        onSuccess: () => {
          // Optimistic update: the server's event stream will eventually
          // catch up, so flip the store here to eliminate the round-trip
          // latency.
          if (op === 'resume') setCurrentTaskState('running');
          if (op === 'pause') setCurrentTaskState('paused');
          if (op === 'kill') setCurrentTaskState('cancelled');
          onAfterControl?.(op);
        },
      },
    );
  };

  return (
    <div className="session-control" data-testid="session-control" data-state={state}>
      <button
        type="button"
        data-testid="session-control-continue"
        data-op="resume"
        className="session-control-btn session-control-resume"
        disabled={!taskId || !canResume || control.isPending}
        onClick={() => run('resume')}
        aria-label={text.continue}
      >
        {text.continue}
      </button>
      <button
        type="button"
        data-testid="session-control-pause"
        data-op="pause"
        className="session-control-btn session-control-pause"
        disabled={!taskId || !canPause || control.isPending}
        onClick={() => run('pause')}
        aria-label={text.pause}
      >
        {text.pause}
      </button>
      <button
        type="button"
        data-testid="session-control-stop"
        data-op="kill"
        className="session-control-btn session-control-stop"
        disabled={!taskId || !canStop || control.isPending}
        onClick={() => run('kill')}
        aria-label={text.stop}
      >
        {text.stop}
      </button>
      {control.isError && (
        <span className="session-control-error" data-testid="session-control-error">
          {(control.error as Error).message}
        </span>
      )}
    </div>
  );
}
