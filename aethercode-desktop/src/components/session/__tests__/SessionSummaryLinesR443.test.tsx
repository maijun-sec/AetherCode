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
import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import {
  SessionSummaryLines,
  sessionSummaryLines,
  sessionSummaryLineCount,
} from '../SessionSummaryLines';

/**
 * R443 — the session row's agent-activity summary lines.
 *
 * ★ These cases are R270's, moved ★ R270 added the `lastAgentEvent` line
 * and the conditional preview line, and pinned them on
 * `SessionListRow` — a component that was never mounted. The daemon filled
 * the field on every row and the desktop's real session list never drew
 * it. The behaviour is now on the LIVE row (`SessionList` renders this
 * component), so the pins move with it: the same six cases, against the
 * component that is actually on screen.
 *
 * The daemon-side companion is `AetherCodeMethodsR270Test`. Together they
 * ensure:
 *   - When the daemon populates `lastAgentEvent`, the row
 *     renders a `→ file_write HeapSortTest.java` line.
 *   - When the row has both an explicit title AND a
 *     different preview, BOTH the lastAgentEvent line and
 *     a "preview" line are shown (preview is the original
 *     first user prompt).
 *   - When title === preview (no rename), the verbatim
 *     preview line is hidden (redundant with title).
 *   - Empty / whitespace lastAgentEvent is hidden.
 *
 * ★ AND THE ROW HEIGHT MUST AGREE ★ the virtual list sizes a row BEFORE it
 * renders it, so `sessionSummaryLineCount` has to count exactly what the
 * component draws — two copies of that rule would clip the row.
 */

describe('R443: the session row summary lines (R270 behaviour, live row)', () => {
  it('renders the arrow + lastAgentEvent when populated', () => {
    render(
      <SessionSummaryLines
        title="fathom-dfa ... R437 验证 取消"
        preview="fathom-dfa ... R437 验证 取消"
        lastAgentEvent="file_write HeapSortTest.java"
      />,
    );
    expect(screen.getByText('file_write HeapSortTest.java')).toBeTruthy();
    expect(screen.getByText('→')).toBeTruthy();
  });

  it('hides the lastAgentEvent line when empty', () => {
    render(
      <SessionSummaryLines
        title="fathom-dfa ... R437 验证 取消"
        preview="fathom-dfa ... R437 验证 取消"
        lastAgentEvent=""
      />,
    );
    expect(screen.queryByText(/file_write/)).toBeNull();
  });

  it('hides the lastAgentEvent line when whitespace only', () => {
    render(
      <SessionSummaryLines
        title="fathom-dfa ... R437 验证 取消"
        preview="fathom-dfa ... R437 验证 取消"
        lastAgentEvent="   "
      />,
    );
    expect(screen.queryByText(/file_write/)).toBeNull();
  });
});

describe('R443: the session row summary lines — the preview line is conditional', () => {
  it('hides the verbatim preview when title === preview (default)', () => {
    // No explicit title — the row's label falls back to the truncated
    // preview. Showing the verbatim preview in quotes would be redundant
    // with the title.
    render(
      <SessionSummaryLines
        title=""
        preview="fathom-dfa ... R437 验证 取消"
        lastAgentEvent="file_write HeapSortTest.java"
      />,
    );
    expect(screen.queryByText(/"fathom-dfa \.\.\. R437 验证 取消"/)).toBeNull();
  });

  it('shows the verbatim preview when title differs from preview', () => {
    // The user renamed the session. Keep the original first prompt
    // visible below the title.
    render(
      <SessionSummaryLines
        title="HeapSort Investigation"
        preview="请在当前目录下生成 java maven 项目"
      />,
    );
    expect(screen.getByText('"请在当前目录下生成 java maven 项目"')).toBeTruthy();
  });

  it('shows BOTH the lastAgentEvent line and the verbatim preview line when renamed', () => {
    render(
      <SessionSummaryLines
        title="HeapSort Investigation"
        preview="请在当前目录下生成 java maven 项目"
        lastAgentEvent="file_write HeapSortTest.java"
      />,
    );
    expect(screen.getByText('file_write HeapSortTest.java')).toBeTruthy();
    expect(screen.getByText('"请在当前目录下生成 java maven 项目"')).toBeTruthy();
  });
});

describe('R443: the row height must agree with what the row draws', () => {
  it('counts zero lines when there is nothing to show', () => {
    expect(sessionSummaryLineCount({})).toBe(0);
    expect(sessionSummaryLineCount({ lastAgentEvent: '   ' })).toBe(0);
    expect(sessionSummaryLineCount({ title: 'a', preview: 'a' })).toBe(0);
  });

  it('counts one line for the agent event alone', () => {
    expect(sessionSummaryLineCount({ lastAgentEvent: 'file_write Foo.java' })).toBe(1);
  });

  it('counts two lines when both are shown', () => {
    expect(
      sessionSummaryLineCount({
        title: 'HeapSort Investigation',
        preview: '请在当前目录下生成 java maven 项目',
        lastAgentEvent: 'file_write HeapSortTest.java',
      }),
    ).toBe(2);
  });

  it('the decision and the count come from the same function', () => {
    const s = {
      title: 'HeapSort Investigation',
      preview: '请在当前目录下生成 java maven 项目',
      lastAgentEvent: 'file_write HeapSortTest.java',
    };
    const lines = sessionSummaryLines(s);
    const counted = (lines.event ? 1 : 0) + (lines.preview ? 1 : 0);
    expect(sessionSummaryLineCount(s)).toBe(counted);
  });
});
