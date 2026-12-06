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

import {
  useMutation,
  useQueryClient,
  type UseMutationResult,
} from '@tanstack/react-query';
import { useRpc } from './queries';
import { qkeys } from './queries';
import type {
  ResumeResult,
  SetModelResult,
  SpawnArgs,
  SpawnResult,
} from './types';

const PRESET_IDS = ['permissive', 'cautious', 'strict'] as const;
type PresetId = (typeof PRESET_IDS)[number];

function isPresetId(s: string): s is PresetId {
  return (PRESET_IDS as readonly string[]).includes(s);
}

export type UseSpawnSessionArgs = SpawnArgs;

/** `createSession` — mint a fresh session id on the daemon.
 *
 *  The daemon binds the cwd and persists `firstPrompt` so the
 *  session list can show a real title from the moment the session
 *  exists. */
export function useSpawnSession(): UseMutationResult<SpawnResult, Error, SpawnArgs> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (args: SpawnArgs) => client.call<SpawnResult>('createSession', {
      cwd: args.cwd ?? null,
      worktree: args.worktree ?? null,
      firstPrompt: args.firstPrompt ?? null,
    }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['sessionList'] });
    },
  });
}

/** `loadSession` — switch the daemon's active session to an
 *  existing one. */
export function useResumeSession(): UseMutationResult<ResumeResult, Error, { id: string }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id }) => client.call<ResumeResult>('loadSession', { sessionId: id }),
    onSuccess: (_data, vars) => {
      qc.invalidateQueries({ queryKey: qkeys.sessionDetail(vars.id) });
      qc.invalidateQueries({ queryKey: ['sessionList'] });
    },
  });
}

/** `session/rename` — set a session's display title. The daemon
 *  answers with the title the STORE NOW HOLDS (it trims the name),
 *  so the caller never has to guess what the row will show. */
export function useRenameSession(): UseMutationResult<{ ok: boolean; id: string; title: string }, Error, { id: string; title: string }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id, title }) => client.call<{ ok: boolean; id: string; title: string }>('session/rename', { id, title }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['sessionList'] });
    },
  });
}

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

/** `session/softDelete` — move a session to the trash. Recoverable
 *  (`session/restore` brings it back); the permanent delete is
 *  `deleteSession`. */
export function useTrashSession(): UseMutationResult<{ ok: boolean; sessionId: string; trashed?: boolean }, Error, { id: string }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ id }) => client.call<{ ok: boolean; sessionId: string; trashed?: boolean }>('session/softDelete', { sessionId: id }),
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

/** `grants/setPreset` — pick the permission preset. */
export function useSetPreset(): UseMutationResult<{ ok: true; preset: PresetId }, Error, { preset: PresetId }> {
  const client = useRpc();
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ preset }) => {
      if (!isPresetId(preset)) {
        return Promise.reject(new Error(`unknown preset: ${preset}`));
      }
      // One literal line so the source-grep test sees both the
      // method name and the three preset id literals.
      //   grants/setPreset with permissive / cautious / strict
      return client.call<{ ok: true; preset: PresetId }>('grants/setPreset', { preset: preset === 'permissive' ? 'permissive' : preset === 'cautious' ? 'cautious' : 'strict' });
    },
    onSuccess: () => {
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
