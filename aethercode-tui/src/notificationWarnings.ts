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
 * R454 -- the warning-toggle registry, in a file that is not a component.
 *
 * ## Why this file exists
 *
 * The registry used to live in
 * `src/components/NotificationSettings.tsx`, next to a standalone
 * `<NotificationSettings />` view.  Nobody ever opened that view, so
 * the file was "imported but never rendered" -- and the one thing in
 * it that IS alive (the registry the notification hub's settings
 * section reads) was living inside a component no user can reach.
 *
 * ⇒ The registry moves HERE.  The component goes.
 *
 * ## The keys
 *
 * Four warning keys, mirrored from the Java
 * `org.aethercode.code.tui.widgets.NotificationSettings`.  The
 * registry is a catalogue of (key, label) pairs; whether a warning
 * is actually DELIVERED is a daemon question, and the daemon
 * exposes no notification RPC at all today -- so the hub is handed
 * an empty toggle list on purpose (see `src/tui.tsx`).
 */

/** Warning key for YOLO-mode acknowledgement. */
export const YOLO_WARNING_KEY = "yolo_mode";

/** Warning key for cold-cache prompt-cost warning. */
export const COLD_CACHE_WARNING_KEY = "cold_cache_warning";

/** Warning key for missing `ripgrep` binary. */
export const RIPGREP_WARNING_KEY = "ripgrep";

/** Warning key for missing TAVILY API key. */
export const TAVILY_WARNING_KEY = "tavily";

/**
 * A single toggle row in the notification settings panel.
 * Mirrors the Java record.
 */
export interface Toggle {
  /** Stable identifier; the host stores the user's choice
   *  against this key. */
  warningKey: string;
  /** Human-readable label rendered in the panel. */
  label: string;
}

/**
 * The static list of warning toggles, in display order.
 * Mirrors the Java `WARNING_TOGGLES`.
 */
export const WARNING_TOGGLES: ReadonlyArray<Toggle> = [
  { warningKey: COLD_CACHE_WARNING_KEY, label: "Warn before expensive cold prompt-cache turns" },
  { warningKey: RIPGREP_WARNING_KEY, label: "Warn when ripgrep is not installed" },
  { warningKey: TAVILY_WARNING_KEY, label: "Warn when TAVILY_API_KEY is not set (web search)" },
  { warningKey: YOLO_WARNING_KEY, label: "Warn when YOLO mode is active (no approval review)" },
];
