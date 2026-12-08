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

// Phase 3: TanStack Query write-side hooks.
//
// All session/task lifecycle mutations live here. The hook return
// type is the canonical `UseMutationResult` so callers can chain
// `onSuccess` / `onError` callbacks for toasts, navigation, or
// cache invalidation.
//
// ★ THE METHOD NAMES AND PARAM NAMES BELOW ARE THE DAEMON'S ★ where
// the daemon names a parameter `sessionId` and this layer's public
// hook argument is called `id`, the hook translates — the wire keeps
// the daemon's vocabulary.
//
// ★ TWO ROADS TO THE DAEMON, ONE OF THEM IS THE PRODUCTION ONE ★
// the store's layer (`src/lib/methods.ts`) is where the desktop's
// production code drives the session lifecycle; this layer is the
// TanStack Query write side for the components that use it. R432
// deleted the four hooks that had ZERO production consumers: three
// of them re-read a path the store already drives, and the fourth had
// no UI at all. A second reader of the same truth that nobody reads
// is a copy that can drift — and one of them HAD drifted (the live
// copy of the `createSession` answer claimed a field the daemon
// never sends; the dead copy was the accurate one).
//
// ★ SO A HOOK HERE MUST HAVE A RENDERED CONSUMER ★ the gate
// `scripts/check-desktop-ui-promises.py` fails when one does not, and
// `scripts/check-desktop-rpc-surface.py` fails when a consumer is
// never rendered.

import {
  useMutation,
  useQueryClient,
  type UseMutationResult,
} from '@tanstack/react-query';
import { useRpc } from './queries';
import type { SetModelResult, SetPresetResult } from './types';

/** `deleteSession` — remove a session for good. The daemon refuses
 *  to delete the ACTIVE session. */
export function useDeleteSession(): UseMutationResult<{ ok: true; sessionId: string; removed: boolean }, Error, { id: string }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id }) => client.call<{ ok: true; sessionId: string; removed: boolean }>('deleteSession', { sessionId: id }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['sessionList'] });
    },
  });
}

/** `session/restore` — bring a soft-deleted session back. */
export function useRestoreSession(): UseMutationResult<{ ok: boolean; sessionId: string }, Error, { id: string }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id }) => client.call<{ ok: boolean; sessionId: string }>('session/restore', { sessionId: id }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['sessionList'] });
    },
  });
}

/** Empty the entire trash (irreversible). The daemon's
 *  `session/trash` method accepts `{ empty: true }` to remove every
 *  soft-deleted session in one call. */
export function useEmptyTrash(): UseMutationResult<{ ok: boolean; deleted?: number }, Error, void> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () => client.call<{ ok: boolean; deleted?: number }>('session/trash', { empty: true }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['sessionList'] });
    },
  });
}

/** `setModel` — switch the session's model. The daemon's
 *  parameter is `model` (the model id), and `sessionId` is
 *  optional: without it the daemon binds the ACTIVE session. */
export function useSetModel(): UseMutationResult<SetModelResult, Error, { id: string; sessionId?: string }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id, sessionId }) =>
      client.call<SetModelResult>('setModel', { model: id, sessionId }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['model', 'list'] });
      qc.invalidateQueries({ queryKey: ['sessionList'] });
    },
  });
}

/** `grants/setPreset` — pick the permission preset.
 *
 *  ★ THE DAEMON VALIDATES THE NAME ★ the client used to keep its own
 *  list of the three preset ids and refuse anything outside it. That
 *  list was a second copy of the daemon's catalogue: it could only
 *  ever agree by luck, and it silently widened the daemon's own error
 *  (the daemon answers `unknown preset: …` for a name it does not
 *  know — the client had no business deciding that first). ⇒ the id
 *  goes over the wire as an opaque string and the daemon has the last
 *  word. */
export function useSetPreset(): UseMutationResult<SetPresetResult, Error, { preset: string }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ preset }) => client.call<SetPresetResult>('grants/setPreset', { preset }),
    onSuccess: () => {
      // ★ THE BADGE COMES FROM THE DAEMON ★ invalidating the grants
      // query re-reads `grants/list`, and the "current preset" the
      // page highlights is the `activePreset` the daemon reports
      // there. The client never assumes the pick took effect.
      qc.invalidateQueries({ queryKey: ['grants'] });
    },
  });
}

/** `grants/revoke` — drop one grant. */
export function useRevokeGrant(): UseMutationResult<{ ok: boolean; id: string }, Error, { id: string }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id }) => client.call<{ ok: boolean; id: string }>('grants/revoke', { id }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['grants'] });
    },
  });
}

/** `grants/clear` — drop the grants of one scope (or all of them
 *  when no scope is named). */
export function useClearGrants(): UseMutationResult<{ ok: boolean; revoked?: number; scope?: string }, Error, { scope?: 'session' | 'project' | 'user' } | void> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (vars) => client.call<{ ok: boolean; revoked?: number; scope?: string }>('grants/clear', vars ?? {}),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['grants'] });
    },
  });
}

/** What the daemon answers to the two control verbs. `cancel`
 *  reports whether a run was actually cancelled; the continuation
 *  flag echoes the session and the flag it now holds. */
export interface TaskControlResult {
  sessionId?: string;
  stopped?: boolean;
  cancelled?: boolean;
  runId?: string;
  reason?: string;
  /** The daemon also reports the continuation flag it holds. */
  continuationStopped?: boolean;
}

/** The three verbs the session control group offers.
 *
 *  ★ THEIR REAL TARGETS ★ `resume` and `pause` are the session's
 *  auto-continuation flag (`setContinuationStopped`), and `kill` is
 *  the daemon's `cancel` — the same call Esc makes. The old
 *  `task/resume` / `task/pause` / `task/kill` names belonged to a
 *  task adapter the daemon never registers. */
export type TaskControlOp = 'resume' | 'pause' | 'kill';

export function useTaskControl(): UseMutationResult<TaskControlResult, Error, { op: TaskControlOp }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ op }: { op: TaskControlOp }) => {
      if (op === 'resume') {
        return client.call<TaskControlResult>('setContinuationStopped', { stopped: false });
      }
      if (op === 'pause') {
        return client.call<TaskControlResult>('setContinuationStopped', { stopped: true });
      }
      // No runId: the daemon owns the run and cancels the one that
      // currently holds this session's run slot.
      return client.call<TaskControlResult>('cancel', {});
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['sessionList'] });
    },
  });
}
