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
import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { PermissionPromptBanner } from '../PermissionPromptBanner';
import { useStore } from '../../store';
import type { ConsentOption } from '../../rpc/types';

/**
 * R493 -- the desktop shows the PLAN the user is being asked to approve.
 *
 * THE GAP. The daemon now asks "approve this plan?" and publishes the
 * plan's items as the ask's input. The banner's input preview only
 * understood STRING values, so a plan (an ARRAY of todos) rendered as
 * "no usable input" -- the banner told the user the request had no
 * input while it was holding the whole plan.
 *
 * THE DECISION. The daemon owns the shape of the ask and the words of
 * the question; the surface owns how it draws them. The items are data
 * the daemon sent, so the surface reads them and draws a list.
 *
 * THESE TESTS. Behaviour (the real store + the real banner): the items
 * are drawn, the title says it is a plan, the sub-tasks hang under the
 * item they belong to, and the "no usable input" hint is gone for a
 * plan. Plus a source pin: the banner reads the todos.
 */

const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
})();

const bannerSrc = readFileSync(join(root, 'src', 'components', 'PermissionPromptBanner.tsx'), 'utf-8');

/** The daemon's three plan answers, as it publishes them. */
const PLAN_OPTIONS: ConsentOption[] = [
  { index: 1, kind: 'once', label: 'Approve this plan', hotkey: 'a', scope: 'session', decision: 'allow', wildcardSubCategory: null },
  { index: 2, kind: 'standard', label: 'Approve plans for the rest of this session', hotkey: 'A', scope: 'session', decision: 'allow', wildcardSubCategory: null },
  { index: 3, kind: 'once', label: 'Reject this plan', hotkey: 'd', scope: 'session', decision: 'deny', wildcardSubCategory: null },
];

const baseState = {
  isStreaming: false,
  isConnected: true,
  currentQuery: null,
  lastChunkTs: 0,
  streamingStartedAt: 0,
  engineState: { state: 'idle' },
  tasks: [],
  currentTaskId: null,
  connectionState: 'connected',
  lastFailedAt: null,
  lastFailedStopReason: null,
  pendingPermissions: [],
  theme: 'dark',
  cwd: null,
  engineStats: null,
} as any;

beforeEach(() => {
  useStore.setState({ ...baseState });
});

afterEach(() => {
  useStore.setState({ ...baseState });
});

function planAsk() {
  return [
    {
      requestId: 'perm-plan',
      tool: 'todo_write',
      input: {
        todos: [
          {
            content: 'write the permission module',
            status: 'in_progress',
            subtasks: [{ id: 's1', content: 'add the scope to the audit row', status: 'pending' }],
          },
          { content: 'add the read-only query RPC', status: 'pending' },
        ],
      },
      reason:
        "Review Plan: the model is proposing a plan with 'todo_write'. Approve this plan before the work starts? (1) [in_progress] write the permission module; (2) [pending] add the read-only query RPC",
      riskLevel: 'medium',
      receivedAt: Date.now(),
      options: PLAN_OPTIONS,
    },
  ];
}

describe('R493 -- the desktop shows the plan it is asked to approve', () => {
  it('draws the plan ITEMS', () => {
    useStore.setState({ pendingPermissions: planAsk() } as any);
    render(<PermissionPromptBanner />);
    const first = screen.getByTestId('perm-plan-item-0');
    expect(first.textContent).toContain('write the permission module');
    expect(first.textContent).toContain('in_progress');
    const second = screen.getByTestId('perm-plan-item-1');
    expect(second.textContent).toContain('add the read-only query RPC');
  });

  it('hangs the SUB-TASKS under the item they belong to', () => {
    useStore.setState({ pendingPermissions: planAsk() } as any);
    render(<PermissionPromptBanner />);
    const first = screen.getByTestId('perm-plan-item-0');
    expect(first.textContent).toContain('add the scope to the audit row');
  });

  it('says it is a PLAN, not a permission wait', () => {
    useStore.setState({ pendingPermissions: planAsk() } as any);
    render(<PermissionPromptBanner />);
    expect(screen.getByText('待批准的计划')).toBeTruthy();
    expect(screen.queryByText('等待权限确认')).toBeNull();
  });

  it('does NOT claim the request has no usable input', () => {
    useStore.setState({ pendingPermissions: planAsk() } as any);
    render(<PermissionPromptBanner />);
    expect(screen.queryByText('no usable input')).toBeNull();
  });

  it('an ORDINARY ask still shows its input preview', () => {
    useStore.setState({
      pendingPermissions: [
        {
          requestId: 'perm-1',
          tool: 'bash',
          input: { command: 'npm install left-pad' },
          reason: 'bash requires approval',
          riskLevel: 'high',
          receivedAt: Date.now(),
        },
      ],
    } as any);
    render(<PermissionPromptBanner />);
    expect(screen.getByText('等待权限确认')).toBeTruthy();
    expect(screen.getByText('npm install left-pad')).toBeTruthy();
  });

  it('the published plan answers are the buttons', () => {
    useStore.setState({ pendingPermissions: planAsk() } as any);
    render(<PermissionPromptBanner />);
    expect(screen.getByTestId('perm-option-1')).toBeTruthy();
    expect(screen.getByTestId('perm-option-2')).toBeTruthy();
    expect(screen.getByTestId('perm-option-3')).toBeTruthy();
    expect(screen.queryByTestId('perm-option-4')).toBeNull();
  });
});

describe('R493 -- source pins', () => {
  it('the banner reads the plan out of the ask input', () => {
    expect(bannerSrc).toMatch(/planItems/);
    expect(bannerSrc).toMatch(/perm-banner-plan/);
  });
});
