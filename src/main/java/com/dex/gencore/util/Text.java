package com.dex.gencore.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;

/** Colour codes ({@code &c}, {@code &#RRGGBB}) to Adventure components, and {@code %placeholder%} filling. */
public final class Text {

    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.builder()
            .character('&').hexCharacter('#').hexColors().useUnusualXRepeatedCharacterHexFormat().build();
    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.builder()
            .character('§').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    private Text() {
    }

    /** {@code &} codes to a component; item names and lore never become italic. */
    public static Component color(String text) {
        if (text == null || text.isEmpty()) return Component.empty();
        return AMPERSAND.deserialize(text).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    public static List<Component> color(List<String> lines) {
        List<Component> out = new ArrayList<>(lines.size());
        for (String line : lines) out.add(color(line));
        return out;
    }

    /** {@code &} codes to legacy {@code §} text (inventory titles set with {@code InventoryView#setTitle}). */
    public static String legacy(String text) {
        return SECTION.serialize(AMPERSAND.deserialize(text == null ? "" : text));
    }

    /** Replaces {@code %key%} with values: {@code fill("a %x%", "x", 1)}. */
    public static String fill(String text, Object... placeholders) {
        if (text == null) return "";
        String out = text;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            out = out.replace("%" + placeholders[i] + "%", String.valueOf(placeholders[i + 1]));
        }
        return out;
    }

    public static List<String> fill(List<String> lines, Object... placeholders) {
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) out.add(fill(line, placeholders));
        return out;
    }

    /** Removes colour codes ({@code &c}, {@code &#RRGGBB}, {@code §x}). */
    public static String plain(String text) {
        if (text == null) return "";
        return text.replaceAll("(?i)&#[0-9a-f]{6}", "").replaceAll("(?i)[&§][0-9a-fk-orx]", "");
    }
}
