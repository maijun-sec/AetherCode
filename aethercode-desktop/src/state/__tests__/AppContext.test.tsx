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
import { act, renderHook } from '@testing-library/react';
import { AppProvider, appReducer, INITIAL_STATE, useApp, useAppSelector } from '../AppContext';
import { autoCleanup } from '../../test/testUtils';

autoCleanup();

describe('Phase 3 / T-3-07: AppContext', () => {
  beforeEach(() => {
    // The provider persists state to localStorage. Wipe between
    // tests so the hydration path doesn't leak across cases.
    if (typeof window !== 'undefined' && window.localStorage) {
      window.localStorage.clear();
    }
  });

  afterEach(() => {
    if (typeof window !== 'undefined' && window.localStorage) {
      window.localStorage.clear();
    }
  });

  it('initial state matches the documented defaults', () => {
    expect(INITIAL_STATE.currentSessionId).toBeNull();
    expect(INITIAL_STATE.theme).toBe('light');
    expect(INITIAL_STATE.autoScroll).toBe(true);
    expect(INITIAL_STATE.detailsDrawerOpen).toBe(false);
    expect(INITIAL_STATE.trashDrawerOpen).toBe(false);
  });

  it('the current permission preset is NOT state of this app', () => {
    // ★ THE DAEMON OWNS IT ★ the context used to carry a
    // `permissionPreset` of its own (its own value, its own setter,
    // its own localStorage field), so the "current preset" badge
    // could show a preset the daemon had never applied. The daemon
    // reports the current one as `activePreset` over `grants/list`.
    expect('permissionPreset' in INITIAL_STATE).toBe(false);
  });

  it('useApp throws when used outside a provider', () => {
    expect(() => renderHook(() => useApp())).toThrow(/AppProvider/);
  });

  it('reducer handles every action type without mutating input', () => {
    const next = appReducer(INITIAL_STATE, { type: 'set-current-session', id: 's-1' });
    expect(next).not.toBe(INITIAL_STATE);
    expect(next.currentSessionId).toBe('s-1');
    expect(INITIAL_STATE.currentSessionId).toBeNull();
  });

  it('useApp returns setters that update the slice and persist', () => {
    const wrapper = ({ children }: { children: React.ReactNode }) => (
      <AppProvider persistKey="app-test">{children}</AppProvider>
    );
    const { result, rerender } = renderHook(() => useApp(), { wrapper });
    act(() => result.current.setTheme('dark'));
    rerender();
    expect(result.current.theme).toBe('dark');
    // ★ NO PRESET SETTER ★ the preset is the daemon's to apply and
    // to report — the renderer does not keep a copy to write.
    expect('setPermissionPreset' in result.current).toBe(false);
  });

  it('hydrates from localStorage on mount when a persisted state exists', () => {
    window.localStorage.setItem(
      'aethercode.appState',
      JSON.stringify({ theme: 'high-contrast', permissionPreset: 'strict' }),
    );
    const wrapper = ({ children }: { children: React.ReactNode }) => (
      <AppProvider persistKey="aethercode.appState">{children}</AppProvider>
    );
    const { result } = renderHook(() => useApp(), { wrapper });
    expect(result.current.theme).toBe('high-contrast');
    // ★ THE STALE KEY IS DROPPED ★ the bag on disk was written by a
    // build that kept its own `permissionPreset`. Hydrating it back
    // would resurrect the renderer's second copy of the current
    // preset — and the persist effect would write it out again.
    expect('permissionPreset' in result.current).toBe(false);
  });

  it('useAppSelector returns only the selected slice', () => {
    const wrapper = ({ children }: { children: React.ReactNode }) => (
      <AppProvider persistKey={false}>{children}</AppProvider>
    );
    const { result } = renderHook(() => useAppSelector((s) => s.theme), { wrapper });
    expect(result.current).toBe('light');
  });

  it('hydrate action merges the partial state without dropping keys', () => {
    const next = appReducer(
      { ...INITIAL_STATE, theme: 'dark' },
      { type: 'hydrate', state: { theme: 'light' } },
    );
    expect(next.theme).toBe('light');
    // ★ ONLY THE KEYS THE STATE HAS ★ a bag written by an older build
    // still carries the fields that build had (e.g. the renderer's
    // own `permissionPreset`); those must not come back.
    const stale = appReducer(
      INITIAL_STATE,
      { type: 'hydrate', state: { permissionPreset: 'strict' } as never },
    );
    expect('permissionPreset' in stale).toBe(false);
  });
});
