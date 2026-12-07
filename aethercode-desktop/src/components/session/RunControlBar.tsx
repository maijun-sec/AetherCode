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
 * The run-control row — the production mount point of the
 * Continue / Pause / Stop buttons.
 *
 * ★ WHY THIS FILE EXISTS ★ the buttons existed, they were wired to the
 * right RPC methods (`setContinuationStopped` / `cancel`), and their own
 * unit tests were green — but **nothing rendered them**. So the user
 * could not find them: the interop post's §4.8 item 15 calls that the
 * third half of the gap, and the one that matters most ("a whole layer
 * written to an imagined shape").
 *
 * ★ THE STATE COMES FROM THE STORE ★ the component used to read
 * `AppContext.currentTaskState` — a field nothing ever wrote (except the
 * component itself, optimistically, while it was not mounted). So the
 * buttons would have been permanently greyed out even once mounted. This
 * file is the producer: it reads what the store actually knows (a run in
 * flight, the daemon's auto-continuation flag, the last failure) and
 * derives the state with the shared vocabulary.
 */

import { useStore } from '../../store';
import { SessionControl } from './SessionControl';
import {
  deriveRunControlState,
  validRunControlActions,
} from '../../state/runControlState';

/**
 * The row itself.
 *
 * ★ IT ONLY APPEARS WHEN THERE IS SOMETHING TO CONTROL ★ an idle session
 * has no run to pause and no continuation to re-arm ⇒ a row of three
 * permanently greyed buttons is noise, not information. The row appears
 * the moment a turn starts, which is exactly when the user looks for it.
 */
export function RunControlBar() {
  const streaming = useStore((s) => s.isStreaming);
  const continuationStopped = useStore((s) => s.continuationStopped);
  const failedStopReason = useStore((s) => s.lastFailedStopReason);
  const currentSessionId = useStore((s) => s.currentSessionId);

  const state = deriveRunControlState({ streaming, continuationStopped, failedStopReason });
  if (validRunControlActions(state).size === 0) return null;

  return (
    <div className="run-control-bar" data-testid="run-control-bar">
      <SessionControl
        // The three verbs act on the SESSION (the daemon's auto-continuation
        // flag and the run that holds the session's run slot), not on a task
        // row — so the session id is the handle, and a session without one
        // means there is nothing to act on.
        taskId={currentSessionId}
        taskState={state}
      />
    </div>
  );
}

export default RunControlBar;
