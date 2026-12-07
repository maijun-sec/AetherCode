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
 * The run-control vocabulary — ONE definition of "what can the user do to
 * this run right now", shared by the producer (the store, which knows what
 * happened) and the consumer (the control row, which draws the buttons).
 *
 * ★ WHY A SEPARATE MODULE ★ the state and the button table used to live
 * inside the component. That made two problems at once: the producer could
 * not reach them (so the producer re-derived the same answers elsewhere),
 * and the component had to own a piece of app state it had no business
 * owning (`AppContext.currentTaskState`, which nothing read).
 *
 * ★ THE TUI HAS THE SAME TABLE ★ `aethercode-tui/src/components/session/
 * SessionControl.tsx` carries a 1:1 copy of `validRunControlActions` (its
 * `validActions`). Two renderers must not disagree about what a button
 * does — so this table is the desktop's copy of that one, and any change
 * here has to be made there too.
 */

/** The lifecycle vocabulary the control renders.
 *
 *  It is the CONTROL's own vocabulary: the daemon's task statuses are
 *  pending / running / completed / failed / killed, and the pause verb
 *  targets the session's auto-continuation flag rather than a task row. */
export type RunControlState =
  | 'running'
  | 'paused'
  | 'completed'
  | 'failed'
  | 'cancelled'
  | 'unknown';

/** The three verbs the control group offers. */
export type RunControlAction = 'continue' | 'pause' | 'stop';

/**
 * Which actions are valid in each state.
 *
 * ★ THE TABLE ★
 *   running   → pause, stop      (a turn is in flight)
 *   paused    → continue, stop    (the auto-continuation is disarmed)
 *   completed → continue          (nothing running; re-arm the auto-run)
 *   failed    → continue, stop    (the turn failed; stop the leftovers)
 *   cancelled → continue          (the user stopped it; re-arm the auto-run)
 *   unknown   → nothing           (there is nothing to control)
 */
export function validRunControlActions(state: RunControlState): ReadonlySet<RunControlAction> {
  switch (state) {
    case 'running':
      return new Set<RunControlAction>(['pause', 'stop']);
    case 'paused':
      return new Set<RunControlAction>(['continue', 'stop']);
    case 'completed':
      return new Set<RunControlAction>(['continue']);
    case 'failed':
      return new Set<RunControlAction>(['continue', 'stop']);
    case 'cancelled':
      return new Set<RunControlAction>(['continue']);
    default:
      return new Set<RunControlAction>();
  }
}

/**
 * Derive the control state from what the app actually knows.
 *
 * @param streaming          a turn is in flight
 * @param continuationStopped the daemon's auto-continuation flag is disarmed
 * @param failedStopReason   the last run's failure kind, or null
 *
 * ★ THE PAUSE FLAG WINS ★ the flag is about the session's automatic work,
 * not about the run in flight — a paused session stays paused while a turn
 * streams. (Same rule as the TUI's `runControlState`.)
 *
 * ★ "UNKNOWN" IS A REAL ANSWER ★ nothing running, nothing paused, no
 * failure ⇒ there is genuinely nothing to control ⇒ every button is
 * disabled. Inventing a "running" here would light up Pause on an idle
 * session.
 */
export function deriveRunControlState(input: {
  streaming: boolean;
  continuationStopped: boolean;
  failedStopReason: string | null;
}): RunControlState {
  if (input.continuationStopped) return 'paused';
  if (input.streaming) return 'running';
  if (input.failedStopReason) return 'failed';
  return 'unknown';
}
