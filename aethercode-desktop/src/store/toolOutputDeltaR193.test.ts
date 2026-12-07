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

import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * source-pin tests for the bash-tool streamed-output
 * plumbing. Previously, the BashTool called {@code ctx.emit(...)}
 * per stdout/stderr line but the engine's messageSink was
 * wired to {@code null} in AetherCodeEngine, so the lines
 * were silently dropped. The user described the symptom as
 * "the mvn command takes a bit long to run" — the runtime was fine, the
 * perception was that nothing was happening during a slow
 * bash tool call.
 *
 * <p>The R193 fix:
 * <ol>
 *   <li>QueryEngine forwards each line as a new
 *       {@code StreamEvent.ToolOutputDelta}.</li>
 *   <li>AetherCodeMethods' eventToMap serialises it as
 *       {@code {type: "tool_output_delta", id, text}}.</li>
 *   <li>The desktop store's {@code rpc.on('stream_event', ...)}
 *       handler routes it to {@code appendToolOutput(id, text)}
 *       which stream-appends the text to the matching tool
 *       event's {@code output} field.</li>
 *   <li>MessageList's auto-scroll useEffect depends on the
 *       {@code steps} array reference (not just
 *       {@code steps.length}) so the scroll-to-bottom fires
 *       on every chunk as the tool's output grows.</li>
 *   <li>The .step-card CSS uses {@code width: 100%} (not
 *       {@code fit-content; max-width: 760px}) so the body
 *       fills the parent .subtask-card / .preparing-body
 *       and the user can read the full streamed output.</li>
 *   <li>Each completed step renders a one-line
 *       {@code .step-summary} at the bottom of the body,
 *       showing "🧠 思考 X 次, ⚡ 执行 Y 条命令, ⏱ Ns" (the R193 footer).</li>
 * </ol>
 *
 * <p>These source-pin tests catch any future refactor that
 * drops one of the six pieces. A regression that, say, moves
 * the auto-scroll dep back to {@code steps.length} would
 * fail the corresponding test even if the chat still looks
 * "fine" in a smoke test (the user has to wait for the
 * bash tool to finish, the scroll never follows the
 * streamed output).
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..');
})();

function readSrc(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

describe('R193: tool_output_delta plumbing', () => {
  it('desktop store must handle tool_output_delta events', () => {
    const src = readSrc('src/store/index.ts');
    // The stream_event switch should have a `case 'tool_output_delta'`
    // that calls appendToolOutput with the (id, text) pair. legacy
    // the switch had no such case, so the line fell through and was
    // silently dropped — making `mvn --version` feel like it took
    // forever (the user saw a blank card for the whole tool run).
    expect(
      src,
      'stream_event switch must have a tool_output_delta case — ' +
        'otherwise BashTool\'s streamed output is silently dropped',
    ).toMatch(/case\s+['"]tool_output_delta['"]\s*:/);
    expect(
      src,
      'tool_output_delta handler must route to appendToolOutput',
    ).toMatch(/appendToolOutput\s*\(\s*toolId\s*,\s*text\s*\)/);
  });

  it('desktop store must expose appendToolOutput action', () => {
    const src = readSrc('src/store/index.ts');
    // The AppState type must declare the new action. Without
    // this declaration the TypeScript compiler errors out, but
    // the source-pin catches a future refactor that deletes
    // it without noticing.
    expect(
      src,
      'AppState must declare appendToolOutput',
    ).toMatch(/appendToolOutput\s*:\s*\(id:\s*string,\s*text:\s*string\)\s*=>\s*void/);
    // The implementation must mutate toolEvents with a functional
    // set() that handles the "first chunk" case (output == null)
    // and the "subsequent chunk" case (output != null, append).
    expect(
      src,
      'appendToolOutput must handle the first chunk (output == null) ' +
        'and subsequent chunks (output += text) without dropping data',
    ).toMatch(/te\.output\s*==\s*null/);
    expect(
      src,
      'appendToolOutput must append to existing output (not REPLACE it)',
    ).toMatch(/te\.output\s*\+\s*sep\s*\+\s*text/);
  });

  it('MessageList auto-scroll must follow tool output growth', () => {
    const src = readSrc('src/components/MessageList.tsx');
    // The auto-scroll useEffect deps must include the `steps`
    // array reference, not just `steps.length`. With only
    // `steps.length` in deps, the effect doesn't re-run while
    // a tool is streaming (the array length is unchanged even
    // though the per-tool `output` field grows). Previously the
    // scroll never followed the streamed output and the user
    // had to manually scroll every few seconds.
    const useEffect = src.match(
      /\}\s*,\s*\[messages,\s*isStreaming,\s*steps[\s\S]*?pinned\]\s*\)/,
    );
    expect(
      useEffect,
      'auto-scroll useEffect should depend on the `steps` array reference ' +
        '(not just steps.length) so it fires on every streamed chunk',
    ).toBeTruthy();
    // It must NOT depend on steps.length alone.
    expect(
      src,
      'auto-scroll useEffect must not depend on steps.length alone ' +
        '— that misses the tool_output_delta stream events',
    ).not.toMatch(
      /\}\s*,\s*\[messages,\s*isStreaming,\s*steps\.length[\s\S]*?pinned\]\s*\)/,
    );
  });

  it('MessageList auto-scroll must use direct scrollTop, not smooth scrollIntoView', () => {
    // Prior round-up: scrollIntoView({behavior:'smooth'}) is
    // async — when many streamed chunks arrive in quick
    // succession, each smooth-scroll gets canceled by the next,
    // leaving the viewport stuck partway down. Direct
    // scrollTop assignment is synchronous and idempotent.
    // The user reported "the panel does not scroll down at all" even with the R193
    // step-array-ref fix in place — root cause was the
    // smooth-scroll behavior. This test pins the post-fix
    // shape so a future refactor that switches back to
    // scrollIntoView fails the build.
    const src = readSrc('src/components/MessageList.tsx');
    expect(
      src,
      'auto-scroll should use direct `scrollTop = scrollHeight` assignment, ' +
        'not `bottomRef.scrollIntoView({behavior:"smooth"})`',
    ).toMatch(/listRef\.current\.scrollTop\s*=\s*listRef\.current\.scrollHeight/);
    // We also need a rAF wrap so the browser has laid out the
    // new content before we measure scrollHeight. Without
    // rAF, scrollHeight reads stale and we under-scroll.
    expect(
      src,
      'auto-scroll should run inside requestAnimationFrame so the browser ' +
        'has laid out the new content before we read scrollHeight',
    ).toMatch(/requestAnimationFrame[\s\S]*?scrollHeight/m);
  });

  it('the live chat body is not capped at 760px', () => {
    const css = readSrc('src/components/MessageList.css');
    // The previous rule was `width: fit-content; max-width: 760px;`
    // which forced the card to hug its content and never fill the
    // parent. The user complained: "I can't see all the content
    // inside, and the frame is a bit narrow -- it should fill the
    // available width".
    // R447 (wave 68, B47): the card is gone; the live body is
    // .agent-block-body. The pin now asks the live question.
    const body = css.match(/\.agent-block-body\s*\{[\s\S]*?\n\}/);
    expect(body, '.agent-block-body block must exist').toBeTruthy();
    const rule = body![0].replace(/\/\*[\s\S]*?\*\//g, '');
    expect(
      rule,
      '.agent-block-body must not be capped at 760px -- that was the root '
        + 'cause of the "narrow box, can\'t see content" complaint',
    ).not.toMatch(/max-width:\s*760px/);
    expect(
      rule,
      '.agent-block-body must fill the available width',
    ).not.toMatch(/width:\s*fit-content/);
  });

  it('agent text + tool events are rendered as a single markdown document', () => {
    // prior round: the agent's output is a single
    // markdown document. The user's R193 feedback said
    // "every step ends with a summary line" — in the new
    // architecture, the summary is the markdown doc itself
    // (the text + the tool events as code blocks). We pin
    // both:
    //   (a) a `stepsToMarkdown` helper that converts
    //       {text, toolEvents} → markdown, and
    //   (b) an `AgentMarkdownMessage` component that
    //       renders the doc via react-markdown.
    const src = readSrc('src/components/MessageList.tsx');
    expect(
      src,
      'buildBlocks helper must exist (R447: it replaces stepsToMarkdown)',
    ).toMatch(/function\s+buildBlocks/);
    // the renderer no longer flattens
    // think + tool events into a single markdown
    // document. The user complained "the tool calls always
    // end up at the very bottom" — previously, react-markdown rendered the
    // whole concatenated string and tool events landed
    // at the document's tail. We now emit one
    // independently-foldable <details> per block
    // (think / tool / result) and each block is a
    // small react-markdown of its own.
    expect(
      src,
      'AgentMarkdownMessage must split output into per-block details (R193)',
    ).toMatch(/function\s+BlockView/);
    expect(
      src,
      'AgentMarkdownMessage must interleave think + tool blocks in time order (R193)',
    ).toMatch(/buildBlocks\(/);
  });

  it('latest streamed tool output is visible immediately (no click-to-expand)', () => {
    // prior round-up: the user complained that the streamed
    // mvn output wasn't visible during the run. prior round
    // fixed this by inlining tool output as code blocks in
    // the agent's markdown document — no more ToolEventPill
    // to click. The streamed output lands in the tool's
    // `output` field and toolEventToMarkdown renders it as
    // a fenced code block, so the user always sees the
    // latest text without interaction.
    const src = readSrc('src/components/MessageList.tsx');
    // Pin: toolEventToMarkdown function exists and emits
    // fenced code blocks. We use simple substring checks
    // because the regex on backticks gets tangled with
    // the JS escape sequences in the source.
    expect(src).toContain('function toolEventToMarkdown');
    expect(src).toContain('trimmed');
    expect(src).toContain('bash');
    // R447 (wave 68, B47): the cursor is no longer appended to a
    // markdown string; it is a live span at the tail of the
    // document.
    expect(src).toContain('className="agent-cursor"');
    expect(src).toContain("'\\u25cd'");
  });

  it('the live block is flat -- no border, no background fill', () => {
    // prior round-up: the user said "the style doesn't look good" and
    // showed a clean white-background example with flat trace items
    // (no border, no background fill).
    // R447 (wave 68, B47): .step-card is gone. The live block is
    // .agent-block (the <details>) -- it must stay flat: no border,
    // no background fill.
    const css = readSrc('src/components/MessageList.css');
    const block = css.match(/\.agent-block\s*\{[\s\S]*?\n\}/);
    expect(block, '.agent-block block must exist').toBeTruthy();
    const body = block![0].replace(/\/\*[\s\S]*?\*\//g, '');
    expect(
      body,
      '.agent-block must drop its border to match the flat-trace style',
    ).not.toMatch(/border:/);
    expect(
      body,
      '.agent-block must drop its background fill to match the flat-trace style',
    ).not.toMatch(/background:/);
  });

  it('the live tool block is an accent rail, not a boxed card', () => {
    // prior round-up: the .step-tool "terminal pill" had a
    // `background: var(--chat-code-bg)` + a full border + a radius,
    // and the user wanted the flat example style.
    // R447 (wave 68, B47): .step-tool is gone. The live
    // .agent-block-tool is an accent RAIL: a left border, square
    // left corners, and no other side. A full border would make it
    // the boxed card the user rejected.
    const css = readSrc('src/components/MessageList.css');
    const tool = css.match(/\.agent-block-tool\s*\{[\s\S]*?\n\}/);
    expect(tool, '.agent-block-tool block must exist').toBeTruthy();
    const body = tool![0].replace(/\/\*[\s\S]*?\*\//g, '');
    expect(body, '.agent-block-tool must carry the accent rail').toMatch(/border-left:/);
    expect(body, '.agent-block-tool must not have a top border').not.toMatch(/border-top:/);
    expect(body, '.agent-block-tool must not have a right border').not.toMatch(/border-right:/);
    expect(body, '.agent-block-tool must not have a bottom border').not.toMatch(/border-bottom:/);
    expect(body, '.agent-block-tool must keep square left corners').toMatch(/border-radius:\s*0\b/);
  });

  it('the live think body must NOT clip long text', () => {
    // prior round: the user reported "the content inside the
    // tiny box is impossible to read" -- the card clipped the
    // think text.
    // R447 (wave 68, B47): the card is gone; the live think body
    // is .agent-block-body. It must not clip and must not be
    // capped at a height.
    const css = readSrc('src/components/MessageList.css');
    const body = css.match(/\.agent-block-body\s*\{[\s\S]*?\n\}/);
    expect(body, '.agent-block-body block must exist').toBeTruthy();
    const rule = body![0].replace(/\/\*[\s\S]*?\*\//g, '');
    expect(
      rule,
      '.agent-block-body must NOT clip -- overflow: hidden on the body '
        + 'silently truncates the think text',
    ).not.toMatch(/overflow:\s*hidden/);
    expect(
      rule,
      '.agent-block-body must not be capped at a max-height',
    ).not.toMatch(/max-height:/);
  });
});
