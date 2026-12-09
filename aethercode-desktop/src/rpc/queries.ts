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

// Phase 3: TanStack Query read-side hooks.
//
// The desktop's TanStack Query v5 layer wraps the JsonRpcClient so
// components get cached, deduped, and re-fetched reads for free.
// Tests can either install a `MockRpcServer` into a real client
// (preferred — exercises the full client surface) or override the
// `client` prop on `<QueryProvider>` for pure unit tests.
//
// ★ THE METHOD NAMES BELOW ARE THE DAEMON'S ★ every name here is
// registered by the daemon (`AetherCodeMethods` / `GrantMethods`), and
// the gate `scripts/check-desktop-rpc-surface.py` keeps that true.

import { useQuery, type UseQueryResult } from '@tanstack/react-query';
import { createElement, createContext, useContext, type ReactNode } from 'react';
import { defaultRpcClient, JsonRpcClient } from './client';
import type {
  GrantsListResult,
  ModelCatalog,
  PermissionAuditResult,
  SessionDetail,
  SessionListResult,
  SessionTokens,
  WorkflowSummary,
} from './types';

// Re-export the mutation hooks too so callers can import every
// RPC surface from a single module if they prefer. The actual
// implementations live in `mutations.ts`.
export {
  useDeleteSession,
  useRestoreSession,
  useSetModel,
  useSetPreset,
  useRevokeGrant,
  useClearGrants,
  useTaskControl,
  useEmptyTrash,
} from './mutations';

/** React context holding the active JsonRpcClient. */
export const JsonRpcClientContext = createContext<JsonRpcClient | null>(null);

export interface RpcProviderProps {
  client?: JsonRpcClient;
  children: ReactNode;
}

export function RpcProvider({ client, children }: RpcProviderProps) {
  // The provider renders the Context with the active client. We
  // use createElement so the file can stay a .ts (some callers
  // expect the .ts extension; the .tsx sibling has the same
  // surface for those who prefer it).
  return createElement(
    JsonRpcClientContext.Provider as any,
    { value: client ?? defaultRpcClient() },
    children,
  );
}

/** Read the active client. Outside a provider the default client
 *  is returned so single-file tests (no provider) can still
 *  call the hooks. */
export function useRpc(): JsonRpcClient {
  const c = useContext(JsonRpcClientContext);
  if (!c) {
    return defaultRpcClient();
  }
  return c;
}

/** Centralised query keys. Components import the constants so
 *  invalidations stay in sync (a `useRestoreSession` mutation
 *  invalidates `qkeys.sessionList()` and the sidebar refetches). */
export const qkeys = {
  sessionList: (opts?: { trashed?: boolean; limit?: number; withPreview?: boolean }) =>
    ['sessionList', opts?.trashed ?? false, opts?.limit ?? 200, opts?.withPreview ?? true] as const,
  sessionDetail: (id: string | null) => ['sessionDetail', id] as const,
  sessionTokens: (id: string | null) => ['sessionTokens', id] as const,
  grants: (scope?: string) => ['grants', scope ?? 'all'] as const,
  permissionAudit: (opts?: {
    limit?: number;
    tool?: string;
    decision?: string;
    actor?: string;
    risk?: string;
    scope?: string;
  }) => ['permissionAudit', opts ?? {}] as const,
  models: () => ['model', 'list'] as const,
  workflows: () => ['workflow', 'list'] as const,
};

/** `listSessions` — sidebar.
 *
 *  ★ THE PARAM NAMES ARE THE DAEMON'S ★ the daemon reads `trashed`
 *  (not `includeTrashed`): `trashed: true` lists ONLY the soft-
 *  deleted rows, and the default call lists only the active ones.
 *  There is no "include both" mode — the trash view asks for the
 *  trashed rows explicitly. */
export function useSessionList(opts?: { trashed?: boolean; limit?: number; withPreview?: boolean }): UseQueryResult<SessionListResult> {
  const client = useRpc();
  return useQuery({
    queryKey: qkeys.sessionList(opts),
    queryFn: () => client.call<SessionListResult>('listSessions', {
      limit: opts?.limit,
      withPreview: opts?.withPreview ?? true,
      trashed: opts?.trashed ?? false,
    }),
  });
}

/** One session's row.
 *
 *  ★ THE DAEMON HAS NO SINGLE-SESSION READ ★ there is no
 *  `session/show` — the daemon's session surface is the LIST. So the
 *  detail is read from `listSessions` and the requested row is
 *  picked out of it. `undefined` means "the daemon does not know
 *  that session", which the drawer renders as an error rather than
 *  as an empty session. */
export function useSessionDetail(id: string | null): UseQueryResult<SessionDetail | undefined> {
  const client = useRpc();
  const sessionId = id;
  return useQuery({
    queryKey: qkeys.sessionDetail(id),
    queryFn: async () => {
      const res = await client.call<SessionListResult>('listSessions', { withPreview: true });
      return res.sessions.find((s) => s.id === sessionId);
    },
    enabled: !!id && !!sessionId,
  });
}

/** `session/tokens` — the per-session cost snapshot.
 *
 *  The daemon reads the session id off `sessionId`; an absent one
 *  falls back to the engine's CURRENT session, which is how the
 *  panel used to show another session's numbers. */
export function useSessionTokens(id: string | null): UseQueryResult<SessionTokens> {
  const client = useRpc();
  const sessionId = id;
  return useQuery({
    queryKey: qkeys.sessionTokens(id),
    queryFn: () => client.call<SessionTokens>('session/tokens', { sessionId }),
    enabled: !!id && !!sessionId,
    refetchInterval: 5_000,
  });
}

/** `grants/list` — permissions page. The daemon answers the WHOLE
 *  envelope: `{ grants, activePreset, presets }`.
 *
 *  ★ THE ENVELOPE, NOT JUST THE ROWS ★ the preset catalogue and the
 *  preset the daemon currently has on record travel with the grant
 *  rows. The page used to read the rows and keep its own copy of
 *  both other facts — so the "current preset" badge could disagree
 *  with the daemon, which is the one that actually applies the
 *  rules. */
export function useGrantsList(scope?: string): UseQueryResult<GrantsListResult> {
  const client = useRpc();
  return useQuery({
    queryKey: qkeys.grants(scope),
    queryFn: () => client.call<GrantsListResult>('grants/list', { scope }),
  });
}

/** `permission/audit` — the PERMISSION trail's read side.
 *
 *  ★ THE TRAIL HAD A WRITER AND NO READER ★ the daemon writes a row
 *  for every tool call it rules on, and until R492 nothing in the
 *  product read them back -- so "which high-risk calls did this
 *  project approve last week?" could only be answered by hand, with a
 *  text editor.
 *
 *  ★ THE PARAMETERS ARE THE DAEMON'S ★ the daemon owns the query
 *  vocabulary (`PermissionAuditQuery` in the permission module), so
 *  the desktop sends the names the daemon reads and does not keep a
 *  copy of the rules. */
export function usePermissionAudit(opts?: {
  limit?: number;
  tool?: string;
  decision?: string;
  actor?: string;
  risk?: string;
  scope?: string;
}): UseQueryResult<PermissionAuditResult> {
  const client = useRpc();
  return useQuery({
    queryKey: qkeys.permissionAudit(opts),
    queryFn: () => client.call<PermissionAuditResult>('permission/audit', { ...opts }),
  });
}

/** `model/list` — model picker. The daemon answers with the whole
 *  catalog: the model rows, the provider rows and the active
 *  picks. */
export function useModelList(): UseQueryResult<ModelCatalog> {
  const client = useRpc();
  return useQuery({
    queryKey: qkeys.models(),
    queryFn: () => client.call<ModelCatalog>('model/list'),
  });
}

/** `listWorkflows` — workflow picker + tab. The daemon answers
 *  `{ workflows, count, dir }`. */
export function useWorkflowList(): UseQueryResult<{ workflows: WorkflowSummary[]; count: number; dir: string }> {
  const client = useRpc();
  return useQuery({
    queryKey: qkeys.workflows(),
    queryFn: () => client.call<{ workflows: WorkflowSummary[]; count: number; dir: string }>('listWorkflows'),
  });
}
