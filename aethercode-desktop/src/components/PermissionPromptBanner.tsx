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

import { useStore, permissionModeLabel } from '../store';
// R444: the shared "why" line — the rule table's verdict, rendered by
// the one component both permission surfaces use.
import { RiskWhy } from './permissions/RiskWhy';
import type { ConsentOption } from '../rpc/types';
import './PermissionPromptBanner.css';

// pending permission requests are surfaced in a banner
// above the message list, not hidden inside the right
// (Telemetry) panel. The legacy flow put PermissionList
// inside the right panel, which is closed by default — so a
// permission request arrived, the model waited, and the user
// never saw the prompt. The model retried the same call
// multiple times in a loop, blocking the whole task.
//
// The new banner mirrors AwaitingDecisionBanner: it's a
// sticky strip above the chat, only visible when there are
// pending requests, with Allow / Deny / Always buttons. The
// user can act immediately without opening any panel.

const RISK_COLOR: Record<string, string> = {
  low: '#6cc28b',
  medium: '#f4c471',
  high: '#f4a371',
  critical: '#f48771',
};

function previewInput(input: unknown): string {
  if (input == null) return '';
  if (typeof input === 'string') return input;
  if (typeof input !== 'object') return String(input);
  const obj = input as Record<string, unknown>;
  const preferred = ['command', 'cmd', 'script', 'file_path', 'path', 'pattern', 'query', 'url', 'uri', 'content', 'input', 'prompt', 'todos', 'id'];
  for (const k of preferred) {
    if (k in obj) {
      const v = obj[k];
      if (typeof v === 'string' && v.trim()) {
        return v.length > 100 ? v.slice(0, 97) + '...' : v;
      }
    }
  }
  return '';
}

// when the input has no usable preview, show a
// tool-aware hint. The previous "(no input)" was
// uninformative — the user couldn't tell if bash was
// missing a command or a file_write was missing a path.
// The hint explains what's wrong so the user can decide
// (e.g. "this is a useless permission request — deny and
// tell the model to add the missing parameter").
function missingInputHint(toolName: string | undefined): string {
  if (!toolName) return '';
  const n = toolName.toLowerCase();
  if (n === 'bash' || n === 'shell' || n === 'exec' || n === 'run_command') {
    return 'missing `command` parameter';
  }
  if (n === 'file_read' || n === 'read_file' || n === 'fileread'
      || n === 'file_write' || n === 'write_file' || n === 'filewrite'
      || n === 'file_edit' || n === 'edit_file' || n === 'fileedit') {
    return 'missing `file_path` parameter';
  }
  if (n === 'web_search') return 'missing `query` parameter';
  if (n === 'web_fetch' || n === 'fetch') return 'missing `url` parameter';
  if (n === 'grep' || n === 'search' || n === 'code_search') return 'missing `pattern` parameter';
  return 'no usable input';
}

function targetFromInput(input: unknown): string | undefined {
  const p = previewInput(input);
  return p || undefined;
}

/**
 * ★ R493: THE PLAN THE USER IS BEING ASKED ABOUT ★
 *
 * <p>The daemon asks "approve this plan?" and publishes the plan's
 * items as the ask's input. The banner draws them as a list: the user
 * is being asked to approve a plan, and a plan they cannot see is a
 * plan they cannot approve.
 *
 * <p>★ WHY THIS SURFACE READS THE ITEMS ITSELF ★ the daemon owns the
 * shape of the answer and the question; the WORDS and the layout are
 * this surface's own. The items themselves are data the daemon sent --
 * the surface does not re-derive them.
 */
type PlanItem = { content: string; status: string; subtasks: string[] };

function planItems(input: unknown): PlanItem[] {
  if (input == null || typeof input !== 'object') return [];
  const todos = (input as Record<string, unknown>).todos;
  if (!Array.isArray(todos)) return [];
  const out: PlanItem[] = [];
  for (const t of todos) {
    if (t == null || typeof t !== 'object') continue;
    const m = t as Record<string, unknown>;
    const subs = Array.isArray(m.subtasks) ? m.subtasks : [];
    out.push({
      content: typeof m.content === 'string' ? m.content : '',
      status: typeof m.status === 'string' ? m.status : '',
      subtasks: subs
        .map((s) => {
          if (s == null || typeof s !== 'object') return '';
          const c = (s as Record<string, unknown>).content;
          return typeof c === 'string' ? c : '';
        })
        .filter((c) => c.length > 0),
    });
  }
  return out;
}

/**
 * ★ R477: THE WORDS, NOT THE ANSWERS ★
 *
 * <p>This table is a LANGUAGE table: it maps an answer's IDENTITY
 * (kind + scope + decision — the three fields the daemon published) to
 * the Chinese words this surface shows for it.  It is NOT a list of
 * answers: the ANSWERS come from the daemon's published matrix, and a
 * renderer that kept its own list of them is exactly the shape R477
 * removed (the desktop used to hard-code eight English labels plus a
 * hand-written wildcard pair, and the TUI kept a key map of its own —
 * two copies of one fact, already drifted).
 *
 * <p>⇒ the daemon owns WHICH answers exist; this surface owns the
 * WORDS it says for them.  An answer this table does not know falls
 * back to the daemon's own English label.
 */
const OPTION_WORDS: Record<string, string> = {
  'once|allow': '允许（仅此一次）',
  'once|deny': '拒绝（仅此一次）',
  'standard|session|allow': '本会话始终允许',
  'standard|session|deny': '本会话始终拒绝',
  'standard|project|allow': '本项目始终允许',
  'standard|project|deny': '本项目始终拒绝',
  'standard|user|allow': '本机始终允许',
  'standard|user|deny': '本机始终拒绝',
};

/** The label this surface shows for one published option. */
export function consentOptionLabel(option: ConsentOption): string {
  if (option.kind === 'wildcard') {
    const sub = option.wildcardSubCategory ?? '';
    return (option.decision === 'allow' ? '允许全部 ' : '拒绝全部 ') + sub;
  }
  return OPTION_WORDS[`${option.kind}|${option.scope}|${option.decision}`] ?? option.label;
}

export function PermissionPromptBanner() {
  const {
    pendingPermissions,
    respondPermission,
    installPermissionOverride,
    // surface the current permission mode in
    // the banner so the user can see "why am I
    // being asked" (主动询问 = ask for everything;
    // 智能授权 = this is a mutation; 始终授权
    // wouldn't prompt at all). The mode is
    // canonical (engineState holds the daemon's
    // authoritative value); we run it through
    // permissionModeLabel for the Chinese label.
    engineState,
  } = useStore();
  // R703-rev: the always-on perm status strip was
  // removed. The user noted the StatusBar's existing
  // `✓ auto-allow` and `▲ auto-allow+` pills already
  // surface the same auto-allow state with toggle
  // affordances, so a separate strip above the chat
  // was redundant. The legacy banner below still
  // renders whenever a permission request is pending.
  if (pendingPermissions.length === 0) return null;

  // Show the OLDEST pending request first (FIFO). The user
  // should answer the first one before the model gets
  // confused. If they want a list view, the right panel still
  // has the full PermissionList.
  const p = pendingPermissions[0];
  const more = pendingPermissions.length - 1;
  // ★ R493: THE PLAN, WHEN THIS ASK IS ABOUT A PLAN ★
  const plan = planItems(p.input);
  const riskColor = RISK_COLOR[(p.riskLevel || '').toLowerCase()] || 'var(--text-dim)';
  // current mode label for the chip. Falls
  // through to '—' if the engine state isn't
  // loaded yet (e.g. the banner mounted before
  // initialize() finished). The chip is purely
  // informational — the user can change the
  // mode from the MessageInput dropdown and
  // future prompts will respect the new mode.
  const currentModeLabel = permissionModeLabel(engineState?.permissionMode);

  const onAllow = () => { void respondPermission(p.requestId, true); };
  const onDeny = () => { void respondPermission(p.requestId, false); };
  const onAlways = (scope: 'session' | 'project' | 'user') => {
    void installPermissionOverride(p.tool, 'allow', targetFromInput(p.input), scope);
  };

  return (
    <div className="perm-banner" role="alert">
      <div className="perm-banner-text">
        <div className="perm-banner-title">
          <span className="perm-banner-icon" style={{ color: riskColor }}>!</span>
          <span>{plan.length > 0 ? '待批准的计划' : '等待权限确认'}</span>
          <span className="perm-banner-tool">{p.tool}</span>
          {p.riskLevel && (
            <span className="perm-banner-risk" style={{ color: riskColor, borderColor: riskColor }}>
              {p.riskLevel}
            </span>
          )}
          {more > 0 && (
            <span className="perm-banner-more" title={`还有 ${more} 个待处理的请求`}>
              +{more}
            </span>
          )}
          {currentModeLabel !== '—' && (
            // tiny chip showing the active
            // permission mode. Tooltip explains
            // what the mode means so a user
            // who's not sure can hover. The
            // chip is intentionally low-key —
            // the action buttons (allow / deny
            // / always) are the focus.
            <span
              className="perm-banner-mode"
              title={`当前权限模式: ${currentModeLabel} — 切换方式: 输入框下拉 (Perm)`}
            >
              {currentModeLabel}
            </span>
          )}
        </div>
        {p.reason && <div className="perm-banner-reason">{p.reason}</div>}
        {/* R444: WHY the daemon is asking. The rules are the daemon's
            own words; the labels are this surface's language. */}
        <RiskWhy
          categories={p.categories}
          matchedRules={p.matchedRules}
          labels={{ why: '为什么需要确认', noRule: '没有匹配到具体规则', categories: '类别' }}
        />
        {plan.length > 0 ? (
          // ★ R493: THE PLAN, AS A LIST ★ the daemon's question carries
          // the items as one line too, but a list is what the user
          // actually reads before answering.
          <ul className="perm-banner-plan">
            {plan.map((item, i) => (
              <li key={i} data-testid={`perm-plan-item-${i}`}>
                <span className="perm-banner-plan-status">{item.status || '—'}</span>
                <span className="perm-banner-plan-content">{item.content}</span>
                {item.subtasks.map((s, j) => (
                  <div key={j} className="perm-banner-plan-sub">
                    ↳ {s}
                  </div>
                ))}
              </li>
            ))}
          </ul>
        ) : previewInput(p.input) ? (
          <code className="perm-banner-input">{previewInput(p.input)}</code>
        ) : (
          // a permission request with no usable
          // input is almost always a model bug (e.g. bash
          // called with no `command`). Surface that
          // explicitly so the user can deny + retry, rather
          // than guessing why the banner is asking.
          <code className="perm-banner-input perm-banner-input-empty">{missingInputHint(p.tool)}</code>
        )}
      </div>
      <div className="perm-banner-actions">
        {p.options && p.options.length > 0 ? (
          // ★ R477: THE DAEMON'S ANSWERS ★ the matrix the daemon
          // published for THIS ask -- one button per answer, answered
          // by INDEX (the daemon looks the option up in its own list,
          // so the answer cannot name an option that was never
          // offered).  The scope travels with the answer, so the
          // daemon installs the rule itself -- no second RPC.
          p.options.map((o) => (
            <button
              key={o.index}
              className={
                'perm-banner-btn'
                + (o.decision === 'allow' && o.kind === 'once' ? ' primary' : '')
                + (o.decision === 'deny' ? ' danger' : '')
              }
              data-testid={`perm-option-${o.index}`}
              title={o.label}
              onClick={() => {
                void respondPermission(p.requestId, o.decision === 'allow', { optionIndex: o.index });
              }}
            >
              {consentOptionLabel(o)}
            </button>
          ))
        ) : (
          // ★ THE FALLBACK ★ an older daemon publishes no matrix, so
          // the banner keeps the buttons it always had.  The "always"
          // buttons install the rule through the settings RPC (the
          // door that exists for a rule nobody is answering an ask
          // about).
          <>
            <button className="perm-banner-btn primary" onClick={onAllow} title="仅此一次允许此工具调用">
              允许
            </button>
            <button className="perm-banner-btn" onClick={() => onAlways('session')} title="本次会话内此工具的所有请求都自动通过">
              本会话始终
            </button>
            <button className="perm-banner-btn" onClick={() => onAlways('project')} title="本项目内此工具的所有请求都自动通过 (落盘 .aethercode/permissions.json)">
              本项目始终
            </button>
            <button className="perm-banner-btn danger" onClick={onDeny} title="拒绝此次请求">
              拒绝
            </button>
          </>
        )}
      </div>
    </div>
  );
}
