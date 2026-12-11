/*
 * Copyright (c) 2026 maijun
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.aethercode.core.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * R493: the PLAN-REVIEW contract -- the one place that owns what a plan
 * review is called, how a plan is identified, and what the model hears
 * when the user rejects one.
 *
 * <p>★ WHY IT LIVES IN CORE ★ the daemon path (the permission policy,
 * the JSON-RPC prompter) and the ACP path (the IDE plugin) must say the
 * SAME thing to the model when a plan is rejected. The ACP module
 * depends on core only -- it cannot see the permission module -- so a
 * constant both of them quote has to live here. Two copies of that
 * sentence would drift, and the drift would be invisible: the model
 * reads one of them while the other one is what a human reads in the
 * transcript.
 *
 * <p>★ WHAT A "PLAN" IS ★ a tool call that proposes one. The
 * {@code Tool#isPlanProposal(Map)} hook answers that, and the daemon's
 * {@code todo_write} is the tool that says yes. A plan is IDENTIFIED by
 * its top-level items -- the set of their contents. Changing a status is
 * the same plan; adding, dropping or rewording an item is a different
 * plan, and a different plan is reviewed again.
 *
 * <p>★ WHY THE IDENTITY IS A SET OF CONTENTS ★ the model rewrites the
 * whole todo list on every call, so the call itself cannot be the unit:
 * a plan of three items is written three or four times while the work
 * runs, and asking about each of those writes would make the review
 * noise. The items are what the user actually approves.
 */
public final class PlanReview {

    private PlanReview() {}

    /** The title a client shows for a plan review. */
    public static final String TITLE = "Review Plan";

    /**
     * The question the daemon asks when a call proposes a plan.
     *
     * <p>It travels in the ask's {@code reason} field, so it is what
     * the user reads next to the buttons.
     *
     * <p>★ THE PLAN TRAVELS IN THE QUESTION ★ the user is asked to
     * approve a plan; a question that does not say what the plan is
     * makes the answer a blind guess. The reason field is the one piece
     * of text BOTH renderers already show (the desktop's banner, the
     * TUI's card and its line mode), so the plan goes there rather than
     * into a new wire field that only one renderer would read.
     *
     * @param toolName the tool that proposes the plan
     * @param input    the call's input (the plan lives in {@code todos})
     */
    public static String question(String toolName, Map<String, Object> input) {
        String tool = toolName == null || toolName.isBlank() ? "the plan tool" : toolName;
        StringBuilder sb = new StringBuilder();
        sb.append(TITLE).append(": the model is proposing a plan with '")
          .append(tool)
          .append("'. Approve this plan before the work starts?");
        String items = itemList(input);
        if (!items.isEmpty()) sb.append(' ').append(items);
        return sb.toString();
    }

    /**
     * The plan's items, as one line.
     *
     * <p>★ ONE LINE ★ both renderers draw the reason as a single piece
     * of text; a multi-line reason would need a renderer change on each
     * side, and the plan would then be drawn by two more pieces of code.
     *
     * <p>★ BOUNDED ★ a plan with thirty items must not push the rest of
     * the question off the screen, and a long item description must not
     * either. What was left out is said, so the reader knows the line
     * is a summary and not the whole plan.
     */
    public static String itemList(Map<String, Object> input) {
        Object todos = input == null ? null : input.get("todos");
        if (!(todos instanceof List<?> list) || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        int total = 0;
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> m)) continue;
            total++;
            if (shown >= MAX_ITEMS) continue;
            shown++;
            String content = text(m.get("content"));
            String status = text(m.get("status"));
            if (shown > 1) sb.append("; ");
            sb.append('(').append(shown).append(')');
            if (!status.isEmpty()) sb.append(" [").append(status).append(']');
            sb.append(' ');
            if (content.length() > MAX_ITEM_CHARS) {
                sb.append(content, 0, MAX_ITEM_CHARS).append("...");
            } else {
                sb.append(content);
            }
        }
        if (total > shown) {
            sb.append("; ... and ").append(total - shown).append(" more");
        }
        return sb.toString();
    }

    /** how many items the one-line plan summary shows. */
    private static final int MAX_ITEMS = 12;

    /** how many characters of one item's description the summary shows. */
    private static final int MAX_ITEM_CHARS = 80;

    private static String text(Object o) {
        return o == null ? "" : o.toString().trim();
    }

    /**
     * What the model hears when the user rejects the plan.
     *
     * <p>★ THE ORDER IS FIXED ★ the verdict first, then the user's own
     * words, then the instruction. The instruction is last because it is
     * what the model has to do next, and burying it under the user's
     * comment is how a model ends up retrying the same plan.
     *
     * @param toolName    the tool that proposed the plan (the model is
     *                    told to use the same one again)
     * @param userComment the user's own words, or null
     */
    public static String rejectionMessage(String toolName, String userComment) {
        String tool = toolName == null || toolName.isBlank() ? "the plan tool" : toolName;
        StringBuilder sb = new StringBuilder("The user rejected the plan.");
        if (userComment != null && !userComment.isBlank()) {
            sb.append(" The user said: ").append(userComment.trim()).append('.');
        }
        sb.append(" Please ask them for feedback on how the plan can be improved, then create a new and improved plan using this same ")
          .append(tool)
          .append(" tool.");
        return sb.toString();
    }

    /**
     * The identity of the plan a call proposes.
     *
     * @return the identity, or the empty string when the input carries no
     *         plan at all
     */
    public static String shape(Map<String, Object> input) {
        if (input == null) return "";
        Object todos = input.get("todos");
        if (!(todos instanceof List<?> list)) return "";
        return shapeOfItems(list);
    }

    /**
     * The identity of a plan that is already a list of items.
     *
     * <p>★ THE TOP-LEVEL ITEMS ONLY ★ a sub-task is a detail of an
     * item, not a separate unit of work the user has to approve; and the
     * sub-task list changes while the item is being done. A plan whose
     * items are the same is the same plan.
     *
     * <p>★ SORTED ★ the model may reorder the list between two writes of
     * the same plan; that is not a new plan.
     *
     * @return the identity, or the empty string when there is no plan
     */
    public static String shapeOfItems(List<?> items) {
        if (items == null || items.isEmpty()) return "";
        List<String> out = new ArrayList<>(items.size());
        for (Object o : items) {
            if (!(o instanceof Map<?, ?> m)) continue;
            Object content = m.get("content");
            String text = content == null ? "" : content.toString().trim();
            out.add(text.isEmpty() ? "<no content>" : text);
        }
        if (out.isEmpty()) return "";
        Collections.sort(out);
        return String.join("\n", out);
    }

    /**
     * Is this the plan the session already holds?
     *
     * <p>★ WHY THE COMPARISON IS AGAINST THE SESSION'S OWN LIST ★ the
     * list is only written when the plan tool actually runs, so the
     * list IS the plan the user accepted. A later write of the same
     * items is that plan with its statuses updated, not a new plan --
     * and asking about it again would be the review becoming noise.
     *
     * @param proposed the identity of the plan the call proposes
     * @param current  the identity of the plan the session holds
     */
    public static boolean samePlan(String proposed, String current) {
        return proposed != null && !proposed.isEmpty() && proposed.equals(current);
    }
}
