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
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { render, screen, act, fireEvent } from '@testing-library/react';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { PermissionPromptBanner } from '../PermissionPromptBanner';
import { useStore } from '../../store';
import type { ConsentOption } from '../../rpc/types';

/**
 * R477 / B49 -- the desktop renders the consent matrix THE DAEMON
 * PUBLISHED.
 *
 * THE GAP. The daemon has carried a ten-option consent matrix since
 * T-250..T-255 and it had NO production caller: the desktop kept its
 * own list of the same answers (eight hard-coded English labels plus a
 * hand-written wildcard pair) in a component (`consent/ConsentModal.tsx`)
 * that never rendered -- `consentRequestId` was only ever set to null.
 * Meanwhile the LIVE surface (`PermissionPromptBanner`) had four
 * buttons: allow / always-session / always-project / deny. No
 * scope-aware DENY, no user scope, no wildcard pair.
 *
 * THE DECISION. The daemon OWNS the list of answers and publishes it in
 * the `permission_request` payload; a renderer may choose the WORDS it
 * shows for an answer, but it may not keep its own list. The answer
 * goes back by INDEX, and the scope travels with it, so the daemon
 * installs the rule itself.
 *
 * THESE TESTS. Behaviour (the real store + the real banner): one
 * button per published option, the wildcard button names its category,
 * clicking an option answers with that option's index, and an older
 * daemon (no matrix) still gets the legacy four buttons. Plus source
 * pins: the banner renders the PUBLISHED options, and the dead
 * consent components are gone.
 */

const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
})();

const bannerSrc = readFileSync(join(root, 'src', 'components', 'PermissionPromptBanner.tsx'), 'utf-8');
const storeSrc = readFileSync(join(root, 'src', 'store', 'index.ts'), 'utf-8');

/** The daemon's ten options, as it publishes them. */
const MATRIX: ConsentOption[] = [
  { index: 1, kind: 'once', label: 'Allow (this once)', hotkey: 'a', scope: 'session', decision: 'allow', wildcardSubCategory: null },
  { index: 2, kind: 'once', label: 'Deny (this once)', hotkey: 'd', scope: 'session', decision: 'deny', wildcardSubCategory: null },
  { index: 3, kind: 'standard', label: 'Allow for the rest of this session', hotkey: 'A', scope: 'session', decision: 'allow', wildcardSubCategory: null },
  { index: 4, kind: 'standard', label: 'Deny for the rest of this session', hotkey: 'D', scope: 'session', decision: 'deny', wildcardSubCategory: null },
  { index: 5, kind: 'standard', label: 'Allow for this project, future sessions', hotkey: 'p', scope: 'project', decision: 'allow', wildcardSubCategory: null },
  { index: 6, kind: 'standard', label: 'Deny for this project, future sessions', hotkey: 'P', scope: 'project', decision: 'deny', wildcardSubCategory: null },
  { index: 7, kind: 'standard', label: 'Allow for me, in all projects', hotkey: 'u', scope: 'user', decision: 'allow', wildcardSubCategory: null },
  { index: 8, kind: 'standard', label: 'Deny for me, in all projects', hotkey: 'U', scope: 'user', decision: 'deny', wildcardSubCategory: null },
  { index: 9, kind: 'wildcard', label: 'Allow all shell.package_install (this project)', hotkey: 'w', scope: 'project', decision: 'allow', wildcardSubCategory: 'shell.package_install' },
  { index: 10, kind: 'wildcard', label: 'Deny all shell.package_install (this project)', hotkey: 'W', scope: 'project', decision: 'deny', wildcardSubCategory: 'shell.package_install' },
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

const realRespondPermission = useStore.getState().respondPermission;
const realInstallPermissionOverride = useStore.getState().installPermissionOverride;

beforeEach(() => {
  useStore.setState({ ...baseState });
});

afterEach(() => {
  useStore.setState({ respondPermission: realRespondPermission });
  useStore.setState({ installPermissionOverride: realInstallPermissionOverride });
  useStore.setState({ ...baseState });
});

function pendingWith(options?: ConsentOption[]) {
  return [
    {
      requestId: 'perm-1',
      tool: 'bash',
      input: { command: 'npm install left-pad' },
      reason: 'bash requires approval',
      riskLevel: 'high',
      receivedAt: Date.now(),
      ...(options ? { options } : {}),
    },
  ];
}

describe('R477 / B49 -- the desktop renders the published consent matrix', () => {
  it('renders ONE BUTTON PER PUBLISHED OPTION', () => {
    useStore.setState({ pendingPermissions: pendingWith(MATRIX) } as any);
    render(<PermissionPromptBanner />);
    for (const o of MATRIX) {
      expect(screen.getByTestId(`perm-option-${o.index}`)).toBeTruthy();
    }
    // ten answers => ten buttons, and NOT the legacy four
    expect(screen.getByTestId('perm-option-10')).toBeTruthy();
  });

  it('the wildcard button names the category it covers', () => {
    useStore.setState({ pendingPermissions: pendingWith(MATRIX) } as any);
    render(<PermissionPromptBanner />);
    const wildcard = screen.getByTestId('perm-option-9');
    expect(wildcard.textContent).toContain('shell.package_install');
    // ... and the daemon's own label is the tooltip, so the answer is
    // never rendered without the daemon's words somewhere.
    expect(wildcard.getAttribute('title')).toBe('Allow all shell.package_install (this project)');
  });

  it('clicking an option answers with THAT option index', async () => {
    const respondPermission = vi.fn();
    useStore.setState({
      pendingPermissions: pendingWith(MATRIX),
      respondPermission,
    } as any);
    render(<PermissionPromptBanner />);
    await act(async () => {
      fireEvent.click(screen.getByTestId('perm-option-6'));
    });
    expect(respondPermission).toHaveBeenCalledTimes(1);
    // option 6 is the project-scope DENY
    expect(respondPermission).toHaveBeenCalledWith('perm-1', false, { optionIndex: 6 });
  });

  it('an OLDER daemon (no matrix) still gets the legacy buttons', () => {
    useStore.setState({ pendingPermissions: pendingWith(undefined) } as any);
    render(<PermissionPromptBanner />);
    expect(screen.queryByTestId('perm-option-1')).toBeNull();
    expect(screen.getByText('允许')).toBeTruthy();
  });
});

describe('R477 / B49 -- source pins', () => {
  it('the banner renders the PUBLISHED options, not a list of its own', () => {
    expect(bannerSrc).toMatch(/p\.options/);
    // the answer goes back by index
    expect(bannerSrc).toMatch(/optionIndex:\s*o\.index/);
  });

  it('the store reads the matrix off the wire', () => {
    expect(storeSrc).toMatch(/readConsentOptions/);
    expect(storeSrc).toMatch(/options,/);
  });

  it('the dead consent components are GONE', () => {
    for (const rel of [
      join('src', 'components', 'consent', 'ConsentModal.tsx'),
      join('src', 'components', 'consent', 'ConsentOption.tsx'),
    ]) {
      expect(existsSync(join(root, rel))).toBe(false);
    }
  });

  it('the dead consentRequestId plumbing is GONE', () => {
    expect(storeSrc).not.toMatch(/consentRequestId/);
  });

  it('the LIVE risk level list is exact (a union with `string` in it is no union)', () => {
    // ★ The declaration the daemon-vocabulary gate compares with the
    // daemon's published list.  It used to end in `| string`, which
    // defeated the union entirely -- and the gate was reading a DEAD DTO
    // for it (R477 deleted that DTO with the component it served).
    expect(storeSrc).toMatch(
      /riskLevel\?:\s*'low'\s*\|\s*'medium'\s*\|\s*'high'\s*\|\s*'critical'\s*;/,
    );
    expect(storeSrc).not.toMatch(/riskLevel\?:\s*[^;\n]*\|\s*string/);
    // ... and the boundary drops anything the daemon did not publish
    expect(storeSrc).toMatch(/readRiskLevel\(/);
  });
});
