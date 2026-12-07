// @vitest-environment jsdom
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
 * R444 — the daemon says WHY it is asking, and the desktop shows it.
 *
 * <p>★ THE PROMISE THAT WAS NOT KEPT ★ the engine has carried a rule table
 * since T-233/T-234: it knows which rules fired for a call and which
 * categories they emit. The permission payload did not — so the user was
 * told "high" and never told which rule made it high. (The TUI even had a
 * component rendering a "Matched rules" section — from a field that never
 * arrived, in a component that was never mounted.)
 *
 * <p>★ THREE STATES, NOT TWO ★ the daemon publishes the fields only when it
 * classified the call, and an EMPTY list is an answer of its own:
 *
 * <ul>
 *   <li>absent → nobody classified this call (or the daemon predates R444)
 *       → the renderer shows NOTHING, because an empty "why" section would
 *       read as "no rule matched" for a call nobody looked at;</li>
 *   <li>present and empty → the table ran and no rule fired;</li>
 *   <li>present and non-empty → the rules that fired.</li>
 * </ul>
 *
 * <p>★ THE LIVE SURFACE IS NOT THE CONSENT MODAL ★ the desktop's
 * {@code components/consent/ConsentModal.tsx} renders only when
 * {@code consentRequestId} names a pending request — and nothing ever sets
 * it to one, so it never renders. The surfaces that DO render are the chat
 * banner and the right-panel list. The explanation therefore lives there.
 */

import { describe, test, expect, beforeEach, afterEach, vi } from 'vitest';
import { render, screen, cleanup } from '@testing-library/react';

const { invokeMock } = vi.hoisted(() => ({
  invokeMock: vi.fn(async (_cmd: string, _args: any): Promise<any> => ({})),
}));

vi.mock('@tauri-apps/api/core', () => ({
  invoke: invokeMock,
}));
vi.mock('@tauri-apps/api/event', () => ({
  listen: vi.fn(async () => () => {}),
  emit: vi.fn(),
}));

import { useStore } from '../../../store';
import { rpc } from '../../../lib/methods';
import { RiskWhy } from '../RiskWhy';
import { PermissionPromptBanner } from '../../PermissionPromptBanner';

beforeEach(() => {
  invokeMock.mockClear();
  useStore.setState({ pendingPermissions: [] });
});

afterEach(() => {
  cleanup();
});

describe('R444 — RiskWhy: the three states', () => {
  test('★ an absent field renders NOTHING (nobody classified the call)', () => {
    const { container } = render(<RiskWhy />);
    // ★ NOT "no rule matched" ★ that would claim the table ran and found
    // nothing — a different fact, with a different meaning.
    expect(container.querySelector('[data-testid="risk-why"]')).toBeNull();
  });

  test('★ an empty list says "no specific rule matched"', () => {
    render(<RiskWhy categories={[]} matchedRules={[]} />);
    const el = screen.getByTestId('risk-why');
    expect(el.textContent).toContain('no specific rule matched');
  });

  test('★ the rules and the categories are shown', () => {
    render(
      <RiskWhy
        categories={['shell.command', 'shell.destructive']}
        matchedRules={['shell.destructive']}
      />,
    );
    const el = screen.getByTestId('risk-why');
    expect(el.textContent).toContain('shell.destructive');
    expect(el.textContent).toContain('shell.command');
  });

  test('the surface may pass its own labels', () => {
    // the chat banner speaks Chinese, the right panel speaks English —
    // the DECISION of what to show is shared, the words are not.
    render(
      <RiskWhy
        matchedRules={[]}
        labels={{ why: '为什么需要确认', noRule: '没有匹配到具体规则', categories: '类别' }}
      />,
    );
    const el = screen.getByTestId('risk-why');
    expect(el.textContent).toContain('为什么需要确认');
    expect(el.textContent).toContain('没有匹配到具体规则');
  });
});

describe('R444 — the store carries the verdict', () => {
  test('the notification\'s rules and categories reach the store', () => {
    rpc.__test_dispatchNotification('permission_request', {
      requestId: 'perm-1',
      tool: 'bash',
      input: { command: 'rm -rf /' },
      reason: 'risky',
      riskLevel: 'critical',
      categories: ['shell.command', 'shell.destructive'],
      matchedRules: ['shell.destructive'],
    });

    const p = useStore.getState().pendingPermissions[0];
    expect(p.matchedRules).toEqual(['shell.destructive']);
    expect(p.categories).toEqual(['shell.command', 'shell.destructive']);
  });

  test('★ a daemon that published no verdict leaves the fields UNDEFINED', () => {
    rpc.__test_dispatchNotification('permission_request', {
      requestId: 'perm-2',
      tool: 'bash',
      input: { command: 'ls' },
      reason: 'risky',
      riskLevel: 'high',
    });

    const p = useStore.getState().pendingPermissions[0];
    // ★ UNDEFINED, NOT [] ★ an empty array would say "the table ran and
    // matched nothing", which is a different claim from "there was no
    // table" — and the renderer draws a different sentence for each.
    expect(p.matchedRules).toBeUndefined();
    expect(p.categories).toBeUndefined();
  });

  test('★ a payload we cannot read is NOT published', () => {
    rpc.__test_dispatchNotification('permission_request', {
      requestId: 'perm-5',
      tool: 'bash',
      input: { command: 'ls' },
      reason: 'risky',
      riskLevel: 'high',
      categories: ['shell.command'],
      matchedRules: [42], // not a rule id
    });

    const p = useStore.getState().pendingPermissions[0];
    // ★ GARBAGE IS NOT A VERDICT ★ a list of numbers is not "the table
    // ran and matched nothing" — it is a payload we cannot read. And the
    // two fields are COUPLED: the categories of a verdict nobody could
    // read are not a verdict either. (Same rule as the TUI's
    // `readPermissionWhy` — the two renderers must agree on what a
    // payload means.)
    expect(p.matchedRules).toBeUndefined();
    expect(p.categories).toBeUndefined();
  });
});

describe('R444 — the LIVE surface shows it', () => {
  test('the chat banner renders the rules that fired', () => {
    rpc.__test_dispatchNotification('permission_request', {
      requestId: 'perm-3',
      tool: 'bash',
      input: { command: 'rm -rf /' },
      reason: 'risky',
      riskLevel: 'critical',
      categories: ['shell.command', 'shell.destructive'],
      matchedRules: ['shell.destructive'],
    });

    render(<PermissionPromptBanner />);
    const el = screen.getByTestId('risk-why');
    expect(el.textContent).toContain('shell.destructive');
    // the banner's own language
    expect(el.textContent).toContain('为什么需要确认');
  });

  test('★ the banner shows nothing when the daemon published no verdict', () => {
    rpc.__test_dispatchNotification('permission_request', {
      requestId: 'perm-4',
      tool: 'bash',
      input: { command: 'ls' },
      reason: 'risky',
      riskLevel: 'high',
    });

    const { container } = render(<PermissionPromptBanner />);
    expect(container.querySelector('[data-testid="risk-why"]')).toBeNull();
  });
});
