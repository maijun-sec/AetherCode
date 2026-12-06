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

// Phase 5 (T-5-11): single model card.
//
// ★ ONLY WHAT THE DAEMON SENDS ★ the model row carries the id, the
// name, the provider, the context window, the max output and the
// PER-1K-TOKEN prices. There is no tier and no capability flags —
// the daemon does not know them, so the card does not draw them.

import type { ModelInfo } from '../../rpc/types';

export interface ModelCardProps {
  model: ModelInfo;
  selected?: boolean;
  onSelect?: (id: string) => void;
  showLastUsed?: boolean;
}

/** The daemon prices per 1K tokens. */
function fmtPrice(per1k: number | undefined): string {
  if (per1k === undefined || per1k === null) return '—';
  if (per1k === 0) return 'free';
  return `$${per1k.toFixed(4)}/1K`;
}

export function ModelCard({ model, selected, onSelect, showLastUsed = true }: ModelCardProps) {
  return (
    <article
      className={`model-card ${selected ? 'selected' : ''}`}
      data-testid={`model-card-${model.id}`}
      data-provider={model.provider}
      aria-selected={!!selected}
    >
      <header className="model-card-header">
        <h3 className="model-card-name" data-testid="model-card-name">{model.name}</h3>
        <span className="model-card-provider" data-testid="model-card-provider">{model.provider}</span>
        {model.default && <span className="model-card-tier" data-testid="model-card-default">default</span>}
      </header>
      <dl className="model-card-stats">
        <div><dt>Context</dt><dd data-testid="model-card-context">{Math.round(model.context / 1000)}k</dd></div>
        <div><dt>Max out</dt><dd data-testid="model-card-maxout">{Math.round(model.maxOutput / 1000)}k</dd></div>
        <div><dt>Input</dt><dd data-testid="model-card-input">{fmtPrice(model.inputPer1k)}</dd></div>
        <div><dt>Output</dt><dd data-testid="model-card-output">{fmtPrice(model.outputPer1k)}</dd></div>
      </dl>
      <footer className="model-card-footer">
        {showLastUsed && model.default && (
          <span className="model-card-last-used" data-testid="model-card-last-used">default</span>
        )}
        {onSelect && (
          <button
            type="button"
            data-testid={`model-card-select-${model.id}`}
            className="model-card-select"
            disabled={!!selected}
            onClick={() => onSelect(model.id)}
          >
            {selected ? 'Active' : 'Use'}
          </button>
        )}
      </footer>
    </article>
  );
}
