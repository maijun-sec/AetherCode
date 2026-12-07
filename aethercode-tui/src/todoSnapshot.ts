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
 * ★ ONE IMPLEMENTATION OF "WHAT ARE THE TODOS" ★
 *
 * The daemon publishes the model's plan as a **snapshot**: the engine
 * calls `AppState.setTodoList`, which fires `onTodoUpdate`, which the
 * protocol layer turns into a JSON-RPC notification:
 *
 *   method = "task_state"
 *   params = { kind: "todo_update", sessionId, params: { todos: [...] } }
 *
 * ★ The rows are the ENGINE's shape, not the renderer's ★ a row is
 * `{ content, status, active_form, subtasks[] }` — `content` is the
 * text of the step (there is no `title`), `active_form` is the
 * "currently doing" phrase, and the sub-tasks hang off the row.
 *
 * ⇒ this module turns that into the flat row the board renders
 * (`{ id, title, status, ... }`), and it is the ONLY place that does:
 * the Ink renderer (`tui.tsx`) and the line renderer (`line.ts`) both
 * call it, so the two surfaces cannot disagree about what a todo row
 * is.
 *
 * ★ WHY IT IS A SEPARATE MODULE ★ the row shape used to be declared
 * FOUR times — in `components/todo/TodoItem.tsx`, twice in `state.ts`
 * (the field and the action), and in `line.ts` (in a looser
 * spelling). Four copies of one fact is four answers, and they had
 * already started to differ. ⇒ one module, and the others import it.
 *
 * ★ IT IS A PLAIN MODULE ON PURPOSE ★ `line.ts` is the line-mode
 * renderer — it must not pull React or Ink in ⇒ this file imports
 * nothing.
 */

/** The four statuses the board can render. */
export type TodoStatus = "pending" | "in_progress" | "completed" | "cancelled";

/** One row of the todo board. */
export interface TodoItemData {
  id: string;
  title: string;
  status: TodoStatus;
  /** Who is working on it: "parent" (the main session)
   *  or "subagent:<id>" (a delegated worker). */
  owner?: string | null;
  startedAt?: number | null;
  completedAt?: number | null;
  /** A short description / detail. The board shows the
   *  first line; the full detail is shown on expand
   *  (in this round the board doesn't yet have an
   *  expand mode — that's T-7's scope). */
  detail?: string | null;
}

/** The wire method the daemon carries the snapshot on. */
export const TODO_SNAPSHOT_METHOD = "task_state";

/** The `kind` that marks the snapshot on that method. */
export const TODO_SNAPSHOT_KIND = "todo_update";

const TODO_STATUSES: readonly string[] = ["pending", "in_progress", "completed", "cancelled"];

/** Read the first present field out of a row. */
function field(o: unknown, names: readonly string[]): unknown {
  if (!o || typeof o !== "object") return undefined;
  const r = o as Record<string, unknown>;
  for (const n of names) {
    if (r[n] !== undefined && r[n] !== null) return r[n];
  }
  return undefined;
}

function fieldStr(o: unknown, names: readonly string[], dflt: string): string {
  const v = field(o, names);
  if (typeof v === "string") return v.length > 0 ? v : dflt;
  if (typeof v === "number" || typeof v === "boolean") return String(v);
  return dflt;
}

function fieldNum(o: unknown, names: readonly string[]): number | null {
  const v = field(o, names);
  if (typeof v === "number" && Number.isFinite(v)) return v;
  if (typeof v === "string" && v.trim() !== "" && Number.isFinite(Number(v))) return Number(v);
  return null;
}

/** The rows of a snapshot, whether it arrives as an array or wrapped
 *  in one of the envelope keys the daemon has used over time. */
function rowsOf(v: unknown): unknown[] {
  if (Array.isArray(v)) return v;
  if (v && typeof v === "object") {
    const r = v as Record<string, unknown>;
    for (const k of ["todos", "items", "entries", "rows"]) {
      if (Array.isArray(r[k])) return r[k] as unknown[];
    }
  }
  return [];
}

/**
 * Turn the daemon's snapshot rows into the board's rows.
 *
 * ★ TOLERANT ON THE FIELD NAMES ★ the engine's row is
 * `{ content, status, active_form }`; the line-mode renderer used to
 * accept `title` / `content` / `text` and the mock used `title` ⇒ all
 * three are read, in that order.
 *
 * ★ AN UNKNOWN STATUS IS NOT A STATUS WE CAN RENDER ★ the board's
 * glyph and colour are keyed by the four known ones ⇒ anything else
 * falls back to "pending" instead of rendering a blank checkbox.
 */
export function normaliseTodoSnapshot(raw: unknown): TodoItemData[] {
  const rows = rowsOf(raw);
  const out: TodoItemData[] = [];
  for (const t of rows) {
    const rawStatus = fieldStr(t, ["status"], "pending");
    const status = (TODO_STATUSES.indexOf(rawStatus) >= 0 ? rawStatus : "pending") as TodoStatus;
    const detail = fieldStr(t, ["detail", "active_form"], "");
    const owner = fieldStr(t, ["owner"], "");
    out.push({
      // the engine's rows have no id of their own ⇒ the board's
      // stable handle is the position in the snapshot.
      id: fieldStr(t, ["id"], String(out.length + 1)),
      title: fieldStr(t, ["title", "content", "text"], "—"),
      status,
      owner: owner ? owner : undefined,
      startedAt: fieldNum(t, ["startedAt", "started_at"]),
      completedAt: fieldNum(t, ["completedAt", "completed_at"]),
      detail: detail ? detail : undefined,
    });
  }
  return out;
}

/**
 * The snapshot carried by a notification, or `null` when the
 * notification is not a snapshot.
 *
 * ★ THE CHECK THAT MATTERS ★ the daemon multiplexes TWO things onto
 * `task_state`: ordinary task transitions (`taskId` + `status`) and
 * the todo snapshot (`kind=todo_update`). A handler that treats every
 * `task_state` as a task transition toasts "task ? → ?" on every plan
 * update and leaves the board empty — that is exactly what the Ink
 * renderer did.
 */
export function todoSnapshotFromNotification(
  method: string,
  params: unknown,
): TodoItemData[] | null {
  if (method !== TODO_SNAPSHOT_METHOD) return null;
  const p = (params ?? {}) as { kind?: string; params?: { todos?: unknown } };
  if (p.kind !== TODO_SNAPSHOT_KIND) return null;
  return normaliseTodoSnapshot(p.params?.todos);
}
