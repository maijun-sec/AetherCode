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

// Phase 5 (T-5-13): WorkflowPicker.
//
// Modal that lists every workflow the daemon knows about,
// with a search box and a "Run" button per row. The picker is the
// launcher for the `runWorkflow` RPC — the user picks a workflow,
// fills in the declared inputs, and the daemon runs the steps.
//
// ★ THE DAEMON'S SHAPE ★ `listWorkflows` answers
// `{ workflows, count, dir }`, and each workflow carries its
// declared inputs as NAMES. There is no `builtin` / `scope` field
// and no per-input metadata — the picker renders what the daemon
// sends.
//
// Visual model:
//
//   ┌──────────────────────────────────────────────┐
//   │ Workflows                              ×    │
//   │ 🔍 [search…]                                  │
//   ├──────────────────────────────────────────────┤
//   │ tdd-feature                               │
//   │   Red → Green → Refactor                   │
//   │   inputs: feature                          │
//   │   [Run ▸]                                 │
//   ├──────────────────────────────────────────────┤
//   │ security-audit                            │
//   │   …                                       │
//   └──────────────────────────────────────────────┘

import { useMemo, useState } from 'react';
import { useWorkflowList, useRpc } from '../../rpc/queries';
import { useMutation, useQueryClient } from '@tanstack/react-query';

export interface WorkflowPickerProps {
  /** When true, the picker is open. */
  open: boolean;
  onClose: () => void;
  /** Optional pre-selected workflow. */
  initialName?: string;
  /** Fired after a successful run. The parent can
   *  navigate to the new session id. */
  onRan?: (result: { ok: boolean; name: string; runId?: string }) => void;
}

export function WorkflowPicker({ open, onClose, initialName, onRan }: WorkflowPickerProps) {
  const client = useRpc();
  const qc = useQueryClient();
  const list = useWorkflowList();
  const run = useMutation({
    mutationFn: async (args: { name: string; inputs: Record<string, unknown> }) => {
      return client.call<{ ok: boolean; runId: string; name: string; stepCount: number; accepted: boolean }>('runWorkflow', args);
    },
    onSuccess: (data, vars) => {
      qc.invalidateQueries({ queryKey: ['workflow', 'list'] });
      onRan?.({ ok: data.ok, name: vars.name, runId: data.runId });
    },
  });
  const [query, setQuery] = useState('');
  const [selectedName, setSelectedName] = useState<string | null>(initialName ?? null);
  const [inputValues, setInputValues] = useState<Record<string, string>>({});

  const items = list.data?.workflows ?? [];
  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return items;
    return items.filter((w) => `${w.name} ${w.description}`.toLowerCase().includes(q));
  }, [items, query]);

  const selected = useMemo(() => items.find((w) => w.name === selectedName) ?? null, [items, selectedName]);

  if (!open) return null;

  return (
    <div className="workflow-picker-backdrop" role="dialog" aria-modal="true" aria-label="Workflow picker">
      <div className="workflow-picker">
        <div className="workflow-picker-head">
          <div className="workflow-picker-title">Workflows</div>
          <button className="workflow-picker-close" onClick={onClose} title="Close (Esc)">×</button>
        </div>
        <div className="workflow-picker-toolbar">
          <input
            className="workflow-picker-search"
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="search workflows…"
            spellCheck={false}
            aria-label="Search workflows"
          />
        </div>
        <div className="workflow-picker-body">
          {list.isLoading ? (
            <div className="workflow-picker-loading">Loading workflows…</div>
          ) : filtered.length === 0 ? (
            <div className="workflow-picker-empty">No workflows match.</div>
          ) : (
            <ul className="workflow-picker-list" role="listbox" aria-label="Workflows">
              {filtered.map((w) => (
                <li
                  key={w.name}
                  className={[
                    'workflow-picker-row',
                    selectedName === w.name ? 'workflow-picker-row-selected' : '',
                  ].filter(Boolean).join(' ')}
                  role="option"
                  aria-selected={selectedName === w.name}
                  onClick={() => setSelectedName(w.name)}
                >
                  <div className="workflow-picker-row-main">
                    <div className="workflow-picker-name">
                      {w.name}
                      {w.stepCount > 0 && <span className="workflow-picker-scope-pill">{w.stepCount} steps</span>}
                    </div>
                    <div className="workflow-picker-desc">{w.description}</div>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </div>
        {selected && (
          <div className="workflow-picker-inputs">
            <div className="workflow-picker-inputs-title">Inputs for <code>{selected.name}</code></div>
            {(!selected.inputs || selected.inputs.length === 0) ? (
              <div className="workflow-picker-inputs-empty">No inputs declared — ready to run.</div>
            ) : (
              <div className="workflow-picker-inputs-grid">
                {(selected.inputs || []).map((input) => (
                  <label key={input} className="workflow-picker-input-row">
                    <span className="workflow-picker-input-name">{input}</span>
                    <input
                      type="text"
                      value={inputValues[input] ?? ''}
                      onChange={(e) => setInputValues((v) => ({ ...v, [input]: e.target.value }))}
                      placeholder={`value for ${input}…`}
                    />
                  </label>
                ))}
              </div>
            )}
          </div>
        )}
        <div className="workflow-picker-foot">
          <span className="workflow-picker-foot-hint">
            {selected ? `Ready to run ${selected.name}` : 'Pick a workflow to continue'}
          </span>
          <button
            className="workflow-picker-run"
            disabled={!selected || run.isPending}
            onClick={() => {
              if (!selected) return;
              run.mutate({ name: selected.name, inputs: inputValues });
            }}
          >
            {run.isPending ? 'running…' : 'Run ▸'}
          </button>
        </div>
      </div>
    </div>
  );
}
