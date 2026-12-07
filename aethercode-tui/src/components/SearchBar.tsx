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
 * search / find bar.
 *
 * Press Ctrl-F to open. A search input appears at the bottom of
 * the scrollback, above the input box. As the user types, the
 * scrollback filters to highlight matching turns (or just
 * scrolls to the first match — see tui.tsx).
 *
 * Press Esc to close. The search is purely client-side; it
 * doesn't talk to the daemon. The user searches the local
 * scrollback (state.turns), not the entire session history.
 *
 * The match logic is a simple case-insensitive substring match
 * over each turn's text + toolName + toolArgs + toolResult +
 * planItems. We re-export the matcher so tests can verify it
 * without a React tree.
 *
 * ★ R421: THE MATCH COUNT IS RENDERED HERE, FROM HERE ★ The bar
 * computes the matches and draws the count; the parent is told the
 * QUERY. There is no second copy of the match list in the state.
 */

import React, { useState, useEffect, useRef } from "react";
import { Box, Text } from "ink";
import TextInput from "ink-text-input";
import { hintFor } from "../componentKeys.js";
import type { Turn } from "../state.js";
import { t, icon } from "../theme.js";

/** search turns by a query string. Returns indices of
 *  matching turns in the order they appear in the input array.
 *  Case-insensitive substring match across text + tool fields. */
export function searchTurns(turns: Turn[], query: string | null | undefined): number[] {
  if (!query) return [];
  const q = query.toLowerCase();
  const out: number[] = [];
  for (let i = 0; i < turns.length; i++) {
    const t = turns[i];
    const hay = [t.text, t.toolName, t.toolArgs, t.toolResult, ...(t.planItems ?? [])]
      .filter(Boolean)
      .join(" ")
      .toLowerCase();
    if (hay.includes(q)) out.push(i);
  }
  return out;
}

interface SearchBarProps {
  turns: Turn[];
  onClose: () => void;
  /**
   * Called with the CURRENT QUERY, on every keystroke and on Enter.
   *
   * <p>★ R421: THE CALLBACK CARRIES THE QUERY, NOT THE INDICES ★ The
   * parent used to be handed the matching turn indices and put them
   * into a state field that nothing read — so the search bar told the
   * user "3 matches" and the parent threw the fact away. The query
   * is the part the parent actually keeps (the bar is re-opened with
   * it), so that is what comes back.
   */
  onCommit: (query: string) => void;
  /** Initial query (e.g. when re-opening after a match). */
  initial?: string;
}

export const SearchBar: React.FC<SearchBarProps> = ({ turns, onClose, onCommit, initial = "" }) => {
  const [query, setQuery] = useState(initial);
  const matches = searchTurns(turns, query);
  const lastQuery = useRef(query);

  // Live-update the match count as the user types. We also notify
  // the parent so the scrollback can highlight the matches.
  useEffect(() => {
    if (query !== lastQuery.current) {
      lastQuery.current = query;
      onCommit(query);
    }
  }, [query, onCommit]);

  return (
    <Box
      borderStyle="single"
      borderColor={t.accent}
      paddingX={1}
      flexDirection="row"
      justifyContent="space-between"
    >
      <Text>
        <Text color={t.accent} bold>
          {icon.search}{" "}
        </Text>
        <TextInput
          value={query}
          onChange={setQuery}
          onSubmit={() => onCommit(query)}
          placeholder="search scrollback…"
        />
      </Text>
      <Text dimColor>
        {query
          ? matches.length === 0
            ? "no matches  "
            : `${matches.length} match${matches.length === 1 ? "" : "es"}  `
          : "type to search  "}
        {hintFor("components/SearchBar.tsx")}
      </Text>
    </Box>
  );
};
