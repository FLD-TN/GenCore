package com.dex.gencore.gui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LayoutTest {

    @Test
    void menuSlotsReadLeftToRightTopToBottom() {
        Layout l = Layout.of(List.of(".........", ".S.G.P.T.", "....U...."), 9, 6);
        assertEquals(3, l.rows(1));
        assertEquals(10, l.slot('S'));
        assertEquals(22, l.slot('U'));
        assertEquals(-1, l.slot('X'), "unused letter = nothing drawn");
    }

    @Test
    void tabLayoutGivesContentIndexes() {
        Layout l = Layout.of(List.of("CCCCCCC", "MMMMMMM", ".OOOOO.", "<OOOOO>", ".OOOOO."), 7, 5);
        assertEquals(7, l.count('C'));
        assertEquals(15, l.count('O'));
        assertEquals(15, l.slot('O'), "first item cell: row 2, column 1");
        assertEquals(21, l.slot('<'));
        assertEquals(27, l.slot('>'));
        assertEquals(l.all('O')[7], l.middle('O'));
    }

    @Test
    void shortAndLongLinesAreFixed() {
        Layout l = Layout.of(List.of("AB", "CDEFGHIJKLMN"), 9, 6);
        assertEquals(0, l.slot('A'));
        assertEquals(9, l.slot('C'));
        assertEquals(-1, l.slot('L'), "past column 9 is cut");
        assertArrayEquals(new int[0], l.all('Z'));
    }
}
