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
// and dispatch `useTaskControl` mutations.
//
// ★ THE REAL TARGETS ★ Continue and Pause drive the session's
// auto-continuation flag (`setContinuationStopped`), and Stop calls
// the daemon's `cancel` — the same call Esc makes. The old
// `task/resume` / `task/pause` / `task/kill` names belonged to a
// task adapter the daemon never registers, so every one of these
// buttons was a no-op in production.
//
// ★ THE STATE IS NOT THIS COMPONENT'S BUSINESS ★ it used to read
// `AppContext.currentTaskState` — a field nothing wrote (except this
// component, optimistically, while it was not mounted anywhere). The
// state now comes from the store through `RunControlBar`, and the
// "which button is valid" table lives in `state/runControlState.ts`
// (a 1:1 copy of the TUI's).
//
// Button enablement rules:
//   Continue — available when the session's auto-continuation is
//              disarmed (paused) or the run is over (completed / failed
//              / cancelled): it re-arms the automatic run.
//   Pause    — available while a turn is in flight.
//   Stop     — available while a turn is in flight or the session is
//              paused.

import { useTaskControl } from '../../rpc/mutations';
import { useStore } from '../../store';
import {
  validRunControlActions,
  type RunControlState,
} from '../../state/runControlState';
import './SessionControl.css';

/** The lifecycle vocabulary this control renders.
 *
 *  It is the CONTROL's own vocabulary: the daemon's task statuses
 *  are pending / running / completed / failed / killed, and the
 *  pause verb targets the session's auto-continuation flag rather
 *  than a task row. */
export type SessionControlState = RunControlState;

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
  const control = useTaskControl();
  const setContinuationStopped = useStore((s) => s.setContinuationStopped);
  const text = { ...DEFAULT_LABELS, ...labels };

  const state: SessionControlState = taskState;
  // ★ ONE TABLE ★ the enablement rules live in `state/runControlState.ts`,
  // shared with the TUI's copy — a second copy inside this component is
  // exactly how the two renderers drifted apart.
  const valid = validRunControlActions(state);
  const canResume = valid.has('continue');
  const canPause = valid.has('pause');
  const canStop = valid.has('stop');

  const run = (op: 'resume' | 'pause' | 'kill') => {
    if (!taskId) return;
    control.mutate(
      { op },
      {
        onSuccess: () => {
          // Optimistic update: the server's event stream will eventually
          // catch up, so flip the local flag here to eliminate the
          // round-trip latency.
          //
          // ★ THE FLAG LIVES IN THE STORE ★ it is app state (the daemon's
          // auto-continuation flag), not component state — and the store is
          // what the producer reads to decide which buttons are live. A
          // copy inside this component would be a second truth, and the
          // buttons would never light up.
          if (op === 'resume') setContinuationStopped(false);
          if (op === 'pause') setContinuationStopped(true);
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
