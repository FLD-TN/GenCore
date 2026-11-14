package com.dex.gencore.gui;

import com.dex.gencore.config.Cfg;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Positions of a menu from its {@code layout} (BoxClans style): one line per row, one letter per slot, the same
 * letter on several slots = a list of slots read left to right, top to bottom; {@code .} = nothing / filler.
 * <ul>
 *     <li>a menu of its own: 9 letters a line, the number of lines = the menu's rows; positions = slots 0-53;</li>
 *     <li>a tab of the main menu: 7 letters a line, 5 lines (the content area); positions = content index 0-34.</li>
 * </ul>
 * Only positions come from here; what an item looks like stays where it always was in the gui file.
 */
public final class Layout {

    private final int width;
    private final List<String> lines;
    private final Map<Character, int[]> pos = new HashMap<>();

    private Layout(List<String> raw, int width, int maxRows) {
        this.width = width;
        List<String> l = new ArrayList<>();
        for (String s : raw) {
            if (l.size() >= maxRows) break;
            String line = s == null ? "" : s;
            if (line.length() > width) line = line.substring(0, width);
            l.add(line + ".".repeat(width - line.length()));
        }
        this.lines = l;
        Map<Character, List<Integer>> tmp = new HashMap<>();
        for (int r = 0; r < l.size(); r++) {
            for (int c = 0; c < width; c++) {
                char ch = l.get(r).charAt(c);
                if (ch == '.' || ch == ' ') continue;
                tmp.computeIfAbsent(ch, k -> new ArrayList<>()).add(r * width + c);
            }
        }
        for (var e : tmp.entrySet()) pos.put(e.getKey(), e.getValue().stream().mapToInt(Integer::intValue).toArray());
    }

    /** A menu of its own: {@code <path>.layout} of the gui file, 9 letters a line, up to 6 lines. */
    public static Layout menu(Cfg gui, String path) {
        return new Layout(gui.list(path + ".layout"), 9, 6);
    }

    /** A tab of the main menu: {@code <path>.layout}, 7 letters a line, 5 lines (content index 0-34). */
    public static Layout tab(Cfg gui, String path) {
        return new Layout(gui.list(path + ".layout"), 7, 5);
    }

    /** Lines given directly (the main menu's frame). */
    public static Layout of(List<String> lines, int width, int maxRows) {
        return new Layout(lines, width, maxRows);
    }

    /** Rows of the menu (at least {@code min}, at most 6). */
    public int rows(int min) {
        return Math.max(min, Math.min(6, lines.size()));
    }

    /** Every position of a letter, in reading order (empty when the letter is not used). */
    public int[] all(char c) {
        int[] p = pos.get(c);
        return p == null ? new int[0] : p;
    }

    /** First position of a letter, -1 when not used (setting -1 does nothing). */
    public int slot(char c) {
        int[] p = pos.get(c);
        return p == null || p.length == 0 ? -1 : p[0];
    }

    /** The {@code i}-th position of a letter, -1 when there are fewer. */
    public int slot(char c, int i) {
        int[] p = pos.get(c);
        return p == null || i < 0 || i >= p.length ? -1 : p[i];
    }

    public int count(char c) {
        return all(c).length;
    }

    /** The middle position of a letter (empty-list icons), -1 when not used. */
    public int middle(char c) {
        int[] p = all(c);
        return p.length == 0 ? -1 : p[p.length / 2];
    }

    public int width() {
        return width;
    }

    /**
     * Content index 0-34 of a tab as a slot number of the default frame (what {@code Pane.slot} takes; the frame
     * moves it where it is configured). -1 stays -1.
     */
    public static int virtual(int contentIndex) {
        return contentIndex < 0 || contentIndex > 34 ? -1 : (contentIndex / 7) * 9 + 2 + contentIndex % 7;
    }

    /** {@link #virtual} of every position of a letter. */
    public int[] virtualAll(char c) {
        int[] p = all(c);
        int[] out = new int[p.length];
        for (int i = 0; i < p.length; i++) out[i] = virtual(p[i]);
        return out;
    }
}
