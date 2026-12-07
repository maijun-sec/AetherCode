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
 * ★ ONE IMPLEMENTATION OF "HOW A LIST-SHAPED RPC ANSWERS" ★
 *
 * R457: the TUI read TWO daemon answers as if they were bare arrays.
 *
 *   * `listTasks`   -- the daemon answers `{ tasks: [...], count: N }`
 *                      (`AetherCodeMethods.listTasks`), and the sidebar's
 *                      "tasks" section read the ANSWER itself as the row
 *                      list.  The read was guarded by `Array.isArray`, so
 *                      the guard was always false and the section showed
 *                      "(none yet)" forever.
 *   * `listProjects` -- the daemon answers `{ projects: [...], current }`
 *                      (`AetherCodeMethods.listProjects`), and BOTH
 *                      renderers read the answer as a bare array while
 *                      reconciling the working directory.  `line.ts` already
 *                      had the right reader for the very same answer in the
 *                      very same file (`asRows`, whose key table lists
 *                      "projects") -- so the file knew the shape on one path
 *                      and guessed it on the other.
 *
 * ⇒ the rows were ALSO wrong even after the envelope was unwrapped: the
 * daemon's task row is `{ id, type, status, description, parentTaskId,
 * createdAtMs, endedAtMs }` -- there is no `name` and no `ts` -- and the
 * status is the daemon's own word (`pending / running / completed / failed /
 * killed`).  The sidebar's glyph table knew `completed` but not `killed`,
 * so a killed task drew the fallback glyph.
 *
 * ⇒ THE STATUS PASSES THROUGH.  The first cut of this module TRANSLATED
 * the daemon's statuses into the sidebar's vocabulary (`completed` -> `done`,
 * `killed` -> `cancelled`).  That was the wrong way round: a translation is a
 * second vocabulary, and it would have HIDDEN the fact that the sidebar did
 * not know `killed`.  ⇒ the reader passes the word through and the
 * sidebar's display table learns it — one vocabulary, the daemon's.
 *
 * ⇒ this module owns the READING, once:
 *   * the envelope key per RPC (`ENVELOPE_KEYS`),
 *   * the wire field names per row (`TASK_WIRE_FIELDS`,
 *     `PROJECT_WIRE_FIELDS`),
 *   * the fact that the status PASSES THROUGH -- there is NO translation
 *     table in this file (see above: a table would be a second vocabulary,
 *     and it would have hidden the missing `killed` glyph),
 *   * the fields the daemon publishes that we deliberately do NOT show
 *     (`TASK_FIELDS_NOT_SHOWN`, `PROJECT_FIELDS_NOT_SHOWN`) -- a dropped
 *     field has to be named, otherwise "we show the task's description" and
 *     "we show the task" are the same sentence.
 *
 * ★ WHY IT IS A SEPARATE MODULE ★ the shape used to be spelled out in
 * FOUR places -- twice in `tui.tsx` (the task poll and the cwd
 * reconciliation), once in `line.ts` (the cwd reconciliation), and once more
 * in the sidebar's own row type.  Four copies of one fact are four
 * answers, and two of them had already started to disagree with the
 * daemon.  ⇒ one module, and the renderers import it.
 *
 * ★ IT IS A PLAIN MODULE ON PURPOSE ★ `line.ts` is the line-mode
 * renderer -- it must not pull React or Ink in ⇒ this file imports nothing.
 */

/** The envelope key each list-shaped RPC carries its rows under. */
export const ENVELOPE_KEYS = {
  listTasks: "tasks",
  listProjects: "projects",
  // R458: `model/list` -> `AetherCodeMethods.listAvailableModels`, which
  // answers `{ ok, models: [...], providers: [...], currentProvider,
  // currentModel, ... }`.
  listAvailableModels: "models",
} as const;

/** The generic try-list, for answers whose envelope key is not pinned. */
export const GENERIC_ENVELOPE_KEYS: readonly string[] = [
  "items",
  "entries",
  "rows",
  "results",
  "sessions",
  "agents",
  "servers",
  "todos",
  "data",
  "projects",
  "workflows",
  "grants",
];

/**
 * Read the rows out of an envelope answer.
 *
 * <p>`raw` is whatever the RPC returned.  A bare array is accepted too --
 * an older daemon answered with one, and a reader that insists on the
 * current shape would turn that into a crash instead of a stale section.
 */
export function envelopeRows(raw: unknown, key: string): unknown[] {
  if (Array.isArray(raw)) return raw;
  if (!raw || typeof raw !== "object") return [];
  const rows = (raw as Record<string, unknown>)[key];
  return Array.isArray(rows) ? rows : [];
}

/**
 * The generic reader: try the known envelope keys in order.
 *
 * <p>This is the line renderer's panel reader.  It is deliberately
 * permissive -- a panel that has to know every RPC's envelope key is a
 * panel that breaks when a new RPC arrives -- but it is ALSO the reason a
 * pinned reader must exist: "try until something is an array" is how a
 * client ends up reading the wrong array.
 */
export function asRows(v: unknown): unknown[] {
  if (Array.isArray(v)) return v;
  if (v && typeof v === "object") {
    const r = v as Record<string, unknown>;
    for (const k of GENERIC_ENVELOPE_KEYS) {
      if (Array.isArray(r[k])) return r[k] as unknown[];
    }
  }
  return [];
}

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

// =====================================================================
// listTasks
// =====================================================================

/**
 * The wire field names of a task row, in ONE place.
 *
 * <p>The LEFT side is the name the sidebar renders; the RIGHT side is the
 * field the daemon publishes.  They differ for two of the four: the daemon
 * calls the human-readable text `description` and the creation stamp
 * `createdAtMs`.
 */
export const TASK_WIRE_FIELDS = {
  id: "id",
  name: "description",
  status: "status",
  ts: "createdAtMs",
} as const;

/**
 * The task fields the daemon publishes that the sidebar does NOT show.
 *
 * <p>Named, not silently dropped: `type` (user / agent), `parentTaskId`
 * (the task graph's edges) and `endedAtMs` (the end stamp) are on the wire
 * and are not on screen.  A reader that showed the description and the age
 * without saying so would look like a complete task row.
 */
export const TASK_FIELDS_NOT_SHOWN: readonly string[] = ["type", "parentTaskId", "endedAtMs"];

/** One row of the sidebar's "tasks" section. */
export interface TaskRow {
  id: string;
  name: string;
  status: string;
  ts: number;
}

/**
 * Read the task rows out of a `listTasks` answer.
 *
 * <p>An answer whose envelope carries no rows yields an empty list -- never
 * a crash, and never the answer object itself mistaken for a row.
 */
export function readTaskRows(raw: unknown): TaskRow[] {
  return envelopeRows(raw, ENVELOPE_KEYS.listTasks).map((r) => ({
    id: fieldStr(r, [TASK_WIRE_FIELDS.id], ""),
    name: fieldStr(r, [TASK_WIRE_FIELDS.name], ""),
    status: fieldStr(r, [TASK_WIRE_FIELDS.status], "").toLowerCase(),
    ts: Number(field(r, [TASK_WIRE_FIELDS.ts]) ?? 0) || 0,
  }));
}

// =====================================================================
// listProjects
// =====================================================================

/** The wire field names of a project row, in ONE place. */
export const PROJECT_WIRE_FIELDS = {
  cwd: "cwd",
  name: "name",
  active: "active",
} as const;

/** The project fields the daemon publishes that the TUI does NOT show. */
export const PROJECT_FIELDS_NOT_SHOWN: readonly string[] = [];

/** One row of the daemon's project list. */
export interface ProjectRow {
  cwd: string;
  name: string;
  active: boolean;
}

/** Read the project rows out of a `listProjects` answer. */
export function readProjectRows(raw: unknown): ProjectRow[] {
  return envelopeRows(raw, ENVELOPE_KEYS.listProjects).map((r) => ({
    cwd: fieldStr(r, [PROJECT_WIRE_FIELDS.cwd], ""),
    name: fieldStr(r, [PROJECT_WIRE_FIELDS.name], ""),
    active: field(r, [PROJECT_WIRE_FIELDS.active]) === true,
  }));
}

/**
 * The project the daemon says is the current one.
 *
 * <p>The daemon marks it with `active: true`; the first row is the
 * fallback, because a list with no active row still has a row.
 */
export function currentProjectRow(raw: unknown): ProjectRow | undefined {
  const rows = readProjectRows(raw);
  return rows.find((p) => p.active) ?? rows[0];
}
