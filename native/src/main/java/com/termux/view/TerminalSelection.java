package com.termux.view;

import com.termux.terminal.TerminalBuffer;
import com.termux.terminal.TerminalRow;
import com.termux.terminal.WcWidth;

/** Inclusive VT cells on a stable screen. History rows have negative coordinates. */
final class TerminalSelection {
    final TerminalBuffer screen;
    private final int columns, rows;
    private int anchor, extent;

    TerminalSelection(TerminalBuffer live, int columns, int rows, int x, int y) {
        screen = live.snapshot();
        this.columns = columns;
        this.rows = rows;
        anchor = extent = y * columns + x;
        selectWord(x, y);
    }

    private int lineStart(int y) {
        while (y > -screen.getActiveTranscriptRows() && screen.getLineWrap(y - 1)) y--;
        return y;
    }

    private int lineEnd(int y) {
        while (y + 1 < rows && screen.getLineWrap(y)) y++;
        return y;
    }

    void selectLines() {
        int first = lineStart(firstRow()), last = lineEnd(lastRow());
        anchor = first * columns;
        extent = (last + 1) * columns - 1;
    }

    private static boolean separator(char c) {
        return Character.isWhitespace(c) || "\"'`<>“”‘’「」。，；！？".indexOf(c) >= 0;
    }

    private void selectWord(int x, int y) {
        int first = lineStart(y), last = lineEnd(y);
        // Avoid assembling megabytes of unbroken output on the UI thread.
        if ((last - first + 1) * columns > 65536) first = last = y;
        String text = screen.getSelectedText(0, first, columns - 1, last);
        int index = PromptChoice.indexAt(text, (y - first) * columns + x);
        if (index < 0 || separator(text.charAt(index))) return;
        int a = index, b = index + 1;
        while (a > 0 && !separator(text.charAt(a - 1))) a--;
        while (b < text.length() && !separator(text.charAt(b))) b++;
        while (a < b && "([{（【".indexOf(text.charAt(a)) >= 0) a++;
        while (b > a && ".,;:!）】".indexOf(text.charAt(b - 1)) >= 0) b--;
        // Keep balanced parentheses inside a URL and brackets in IPv6 addresses.
        for (int i = 0; i < 3 && b > a; i++) {
            char open = "([{".charAt(i), close = ")]}".charAt(i);
            if (text.charAt(b - 1) != close) continue;
            int balance = 0;
            for (int j = a; j < b; j++) {
                if (text.charAt(j) == open) balance++;
                if (text.charAt(j) == close) balance--;
            }
            while (balance < 0 && b > a && text.charAt(b - 1) == close) { b--; balance++; }
        }
        if (a >= b) return;
        anchor = first * columns + width(text, 0, a);
        extent = anchor + Math.max(1, width(text, a, b)) - 1;
    }

    private static int width(String text, int from, int to) {
        int cells = 0;
        for (int i = from; i < to; ) {
            int cp = text.codePointAt(i);
            cells += Math.max(0, WcWidth.width(cp));
            i += Character.charCount(cp);
        }
        return cells;
    }

    private TerminalRow line(int y) {
        return screen.allocateFullLineIfNecessary(screen.externalToInternalRow(y));
    }

    int firstRow() { return Math.floorDiv(Math.min(anchor, extent), columns); }
    int lastRow() { return Math.floorDiv(Math.max(anchor, extent), columns); }

    // Include both cells of a wide glyph, even when dragging in reverse.
    int firstColumn() {
        int x = Math.floorMod(Math.min(anchor, extent), columns);
        TerminalRow row = line(firstRow());
        return x > 0 && row.findStartOfColumn(x - 1) == row.findStartOfColumn(x) ? x - 1 : x;
    }

    int lastColumn() {
        int x = Math.floorMod(Math.max(anchor, extent), columns);
        TerminalRow row = line(lastRow());
        return x + 1 < columns && row.findStartOfColumn(x) == row.findStartOfColumn(x + 1) ? x + 1 : x;
    }

    void grab(boolean start) {
        anchor = start ? lastRow() * columns + lastColumn() : firstRow() * columns + firstColumn();
    }

    void startAt(int x, int y) { anchor = y * columns + x; }
    void extend(int x, int y) { extent = y * columns + x; }

    String text() {
        return screen.getSelectedText(firstColumn(), firstRow(), lastColumn(), lastRow());
    }
}
