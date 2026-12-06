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

// @vitest-environment jsdom
import { describe, it, expect, vi } from 'vitest';
import { screen, fireEvent } from '@testing-library/react';
import { TestProviders } from '../../../test/testUtils';
import { autoCleanup } from '../../../test/testUtils';
import { ModelCard } from '../ModelCard';
import type { ModelInfo } from '../../../rpc/types';

// The daemon's model row: no tier, no capability flags, and the
// prices are per 1K tokens.
const model: ModelInfo = {
  id: 'm-1',
  name: 'MiniMax-M3',
  provider: 'MiniMax',
  apiKeyEnv: 'MINIMAX_API_KEY',
  hasApiKey: true,
  inputPer1k: 0.003,
  outputPer1k: 0.015,
  context: 200_000,
  maxOutput: 16_000,
  default: true,
};

autoCleanup();

describe('Phase 5 / T-5-11: ModelCard', () => {
  it('renders the name and the provider', () => {
    renderInProvider({ model, onSelect: vi.fn() });
    expect(screen.getByTestId('model-card-name').textContent).toBe('MiniMax-M3');
    expect(screen.getByTestId('model-card-provider').textContent).toBe('MiniMax');
  });

  it('formats context + max output in k', () => {
    renderInProvider({ model, onSelect: vi.fn() });
    expect(screen.getByTestId('model-card-context').textContent).toBe('200k');
    expect(screen.getByTestId('model-card-maxout').textContent).toBe('16k');
  });

  it('formats pricing per 1K tokens', () => {
    renderInProvider({ model, onSelect: vi.fn() });
    expect(screen.getByTestId('model-card-input').textContent).toBe('$0.0030/1K');
    expect(screen.getByTestId('model-card-output').textContent).toBe('$0.0150/1K');
  });

  it('marks the provider default', () => {
    renderInProvider({ model, onSelect: vi.fn() });
    expect(screen.getByTestId('model-card-default').textContent).toBe('default');
  });

  it('omits the default marker when the model is not the provider default', () => {
    renderInProvider({ model: { ...model, default: false }, onSelect: vi.fn() });
    expect(screen.queryByTestId('model-card-default')).toBeNull();
  });

  it('onSelect is invoked with the model id when the button is clicked', () => {
    const onSelect = vi.fn();
    renderInProvider({ model, onSelect });
    fireEvent.click(screen.getByTestId('model-card-select-m-1'));
    expect(onSelect).toHaveBeenCalledWith('m-1');
  });

  it('disables the select button when selected is true', () => {
    renderInProvider({ model, selected: true, onSelect: vi.fn() });
    expect(screen.getByTestId('model-card-select-m-1').hasAttribute('disabled')).toBe(true);
  });
});

function renderInProvider(props: React.ComponentProps<typeof ModelCard>) {
  const { render } = require('@testing-library/react');
  return render(
    <TestProviders>
      <ModelCard {...props} />
    </TestProviders>,
  );
}
