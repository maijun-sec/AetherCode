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

// Phase 3: top-level app state (T-3-07).
//
// The brief specifies four pieces of state:
//
//   - currentSessionId   (string | null) — the active session
//   - theme              ('light' | 'dark' | 'solarized-light' | 'solarized-dark' | 'high-contrast')
//
// We also carry a few derived helpers (`taskControl`, `selectedModelId`)
// so the rest of the tree doesn't have to thread props. The reducer is
// intentionally narrow — anything that needs server state lives in
// TanStack Query, not here.
//
// ★ R431: THE RIGHT PANEL'S TAB IS NOT HERE ★ this context used to
// carry a `rightPanelTab` state and a `setRightPanelTab` setter — and
// NOTHING ever read them (the panel's tab lives in `App.tsx`'s local
// state). Worse, this copy's vocabulary named three tabs the panel
// does not have (`todos`, `tokens`, `details`) and missed five it
// does. ⇒ dead state with a wrong vocabulary is worse than no state:
// it looks like the truth. The vocabulary now lives in ONE module,
// `state/rightPanelTabs.ts`.
//
// ★ THE PERMISSION PRESET IS NOT HERE EITHER ★ this context used to
// carry a `permissionPreset` (its own value, its own setter, its own
// localStorage field). The daemon is the one that applies presets and
// the one that records which preset is current — it reports that as
// `activePreset` over `grants/list`. A second copy in the renderer
// could only ever disagree with it (it did: the badge showed a preset
// the daemon had never applied). ⇒ the current preset is read from
// the daemon, never remembered here.

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useReducer,
  type ReactNode,
} from 'react';

export type ThemeName =
  | 'light'
  | 'dark'
  | 'solarized-light'
  | 'solarized-dark'
  | 'high-contrast';

export interface AppState {
  currentSessionId: string | null;
  theme: ThemeName;
  selectedModelId: string | null;
  /** Tristate: 'idle' when no model call is in flight; the rest mirror
   *  the ChatView's auto-scroll behaviour. */
  streaming: boolean;
  /** Auto-scroll lock — when the user has scrolled up to read older
   *  messages, we stop yanking the view to the bottom on new chunks. */
  autoScroll: boolean;
  /** Consent modal visibility (10-option dialog). */
  consentRequestId: string | null;
  /** Drawer visibility for the session details panel. */
  detailsDrawerOpen: boolean;
  /** Trash view visibility (full page or side drawer). */
  trashDrawerOpen: boolean;
}

/** The state keys a persisted bag may carry.
 *
 *  ★ WHY A WHITELIST ★ the bag on disk outlives the code that wrote
 *  it: an older build's bag still holds `permissionPreset`, the
 *  renderer's own copy of the current preset. Hydrating that key
 *  back in would keep a stale second copy of the truth alive — and
 *  the persist effect would write it straight back out. ⇒ a key the
 *  state no longer has is dropped on the way in. */
const STATE_KEYS = [
  'currentSessionId',
  'theme',
  'selectedModelId',
  'streaming',
  'autoScroll',
  'consentRequestId',
  'detailsDrawerOpen',
  'trashDrawerOpen',
] as const satisfies readonly (keyof AppState)[];

/** Keep only the keys the state still has. */
function pickKnownState(raw: unknown): Partial<AppState> {
  if (!raw || typeof raw !== 'object') return {};
  const src = raw as Record<string, unknown>;
  const out: Record<string, unknown> = {};
  for (const key of STATE_KEYS) {
    if (key in src) out[key] = src[key];
  }
  return out as Partial<AppState>;
}

export const INITIAL_STATE: AppState = {
  currentSessionId: null,
  theme: 'light',
  selectedModelId: null,
  streaming: false,
  autoScroll: true,
  consentRequestId: null,
  detailsDrawerOpen: false,
  trashDrawerOpen: false,
};

export type AppAction =
  | { type: 'set-current-session'; id: string | null }
  | { type: 'set-theme'; theme: ThemeName }
  | { type: 'set-selected-model'; id: string | null }
  | { type: 'set-streaming'; streaming: boolean }
  | { type: 'set-auto-scroll'; on: boolean }
  | { type: 'set-consent-request'; id: string | null }
  | { type: 'set-details-drawer'; open: boolean }
  | { type: 'set-trash-drawer'; open: boolean }
  | { type: 'hydrate'; state: Partial<AppState> };

/** Pure reducer. The actions are designed to be discriminated unions
 *  so a future "play a transition" action doesn't accidentally flip
 *  the theme. */
export function appReducer(state: AppState, action: AppAction): AppState {
  switch (action.type) {
    case 'set-current-session':
      return { ...state, currentSessionId: action.id };
    case 'set-theme':
      return { ...state, theme: action.theme };
    case 'set-selected-model':
      return { ...state, selectedModelId: action.id };
    case 'set-streaming':
      return { ...state, streaming: action.streaming };
    case 'set-auto-scroll':
      return { ...state, autoScroll: action.on };
    case 'set-consent-request':
      return { ...state, consentRequestId: action.id };
    case 'set-details-drawer':
      return { ...state, detailsDrawerOpen: action.open };
    case 'set-trash-drawer':
      return { ...state, trashDrawerOpen: action.open };
    case 'hydrate':
      // ★ ONLY THE KEYS THE STATE HAS ★ see `STATE_KEYS` — a bag
      // written by an older build must not resurrect a field the
      // state no longer carries.
      return { ...state, ...pickKnownState(action.state) };
    default:
      return state;
  }
}

export interface AppContextValue extends AppState {
  setCurrentSessionId: (id: string | null) => void;
  setTheme: (theme: ThemeName) => void;
  setSelectedModelId: (id: string | null) => void;
  setStreaming: (streaming: boolean) => void;
  setAutoScroll: (on: boolean) => void;
  setConsentRequestId: (id: string | null) => void;
  setDetailsDrawerOpen: (open: boolean) => void;
  setTrashDrawerOpen: (open: boolean) => void;
  /** Bulk hydration — used by the persistence layer (localStorage
   *  on mount) and by the re-attach handler. */
  hydrate: (state: Partial<AppState>) => void;
}

const AppContext = createContext<AppContextValue | null>(null);

export interface AppProviderProps {
  children: ReactNode;
  /** Optional initial state (e.g. hydrated from localStorage). */
  initial?: Partial<AppState>;
  /** localStorage key for persistence. Set to `false` to disable. */
  persistKey?: string | false;
}

/** Top-level provider. The provider owns the reducer; children read
 *  the bound helpers via {@link useApp}. */
export function AppProvider({ children, initial, persistKey = 'aethercode.appState' }: AppProviderProps) {
  const [state, dispatch] = useReducer(
    appReducer,
    { ...INITIAL_STATE, ...initial },
  );

  // Hydrate from localStorage on mount. Failures (private mode, quota,
  // malformed JSON) are silent — the reducer's defaults are
  // authoritative.
  useEffect(() => {
    if (persistKey === false) return;
    if (typeof window === 'undefined' || !window.localStorage) return;
    try {
      const raw = window.localStorage.getItem(persistKey);
      if (!raw) return;
      const parsed = JSON.parse(raw) as Partial<AppState>;
      if (parsed && typeof parsed === 'object') dispatch({ type: 'hydrate', state: parsed });
    } catch {
      /* ignore */
    }
  }, [persistKey]);

  // Persist on change. Throttled via the reducer's batching — every
  // dispatch re-runs this effect, so a rapid sequence of actions
  // only writes the final state.
  useEffect(() => {
    if (persistKey === false) return;
    if (typeof window === 'undefined' || !window.localStorage) return;
    try {
      window.localStorage.setItem(persistKey, JSON.stringify(state));
    } catch {
      /* quota / private mode — ignore */
    }
  }, [state, persistKey]);

  const value = useMemo<AppContextValue>(() => ({
    ...state,
    setCurrentSessionId: (id) => dispatch({ type: 'set-current-session', id }),
    setTheme: (theme) => dispatch({ type: 'set-theme', theme }),
    setSelectedModelId: (id) => dispatch({ type: 'set-selected-model', id }),
    setStreaming: (s) => dispatch({ type: 'set-streaming', streaming: s }),
    setAutoScroll: (on) => dispatch({ type: 'set-auto-scroll', on }),
    setConsentRequestId: (id) => dispatch({ type: 'set-consent-request', id }),
    setDetailsDrawerOpen: (open) => dispatch({ type: 'set-details-drawer', open }),
    setTrashDrawerOpen: (open) => dispatch({ type: 'set-trash-drawer', open }),
    hydrate: (s) => dispatch({ type: 'hydrate', state: s }),
  }), [state]);

  return <AppContext.Provider value={value}>{children}</AppContext.Provider>;
}

/** Hook. Throws if used outside a provider — the call site has
 *  wired something wrong. */
export function useApp(): AppContextValue {
  const ctx = useContext(AppContext);
  if (!ctx) {
    throw new Error('useApp must be used inside <AppProvider>');
  }
  return ctx;
}

/** Read-only selector hook for components that only need one slice. */
export function useAppSelector<T>(selector: (state: AppState) => T): T {
  const ctx = useApp();
  return selector(ctx);
}

/** Stable dispatchers for actions. Identical to the helpers on
 *  `useApp()` but in their own hook for ergonomics. */
export function useAppDispatch() {
  const ctx = useApp();
  return useCallback((action: AppAction) => {
    // We re-dispatch through the helpers on the context rather
    // than touching the reducer directly so persistence stays in
    // sync. (The helpers map 1:1 to the reducer actions.)
    switch (action.type) {
      case 'set-current-session': return ctx.setCurrentSessionId(action.id);
      case 'set-theme': return ctx.setTheme(action.theme);
      case 'set-selected-model': return ctx.setSelectedModelId(action.id);
      case 'set-streaming': return ctx.setStreaming(action.streaming);
      case 'set-auto-scroll': return ctx.setAutoScroll(action.on);
      case 'set-consent-request': return ctx.setConsentRequestId(action.id);
      case 'set-details-drawer': return ctx.setDetailsDrawerOpen(action.open);
      case 'set-trash-drawer': return ctx.setTrashDrawerOpen(action.open);
      case 'hydrate': return ctx.hydrate(action.state);
      default: return;
    }
  }, [ctx]);
}
