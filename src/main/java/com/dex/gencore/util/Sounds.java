package com.dex.gencore.util;

import com.dex.gencore.config.Cfg;
import org.bukkit.entity.Player;

/**
 * {@code sounds.<name>} of config.yml: {@code 'minecraft:ui.button.click 1 1'} (key, volume, pitch); empty = silent.
 * Played by key so no Sound registry lookup is needed.
 */
public final class Sounds {

    private volatile Cfg cfg;

    public void configure(Cfg cfg) {
        this.cfg = cfg;
    }

    private void play(Player p, String name, String fallback) {
        if (p == null || cfg == null) return;
        String spec = cfg.str("sounds." + name, fallback).trim();
        if (spec.isEmpty()) return;
        String[] parts = spec.split("\\s+");
        float volume = 1;
        float pitch = 1;
        try {
            if (parts.length > 1) volume = Float.parseFloat(parts[1]);
            if (parts.length > 2) pitch = Float.parseFloat(parts[2]);
        } catch (NumberFormatException ignored) {
            // defaults
        }
        p.playSound(p.getLocation(), parts[0], volume, pitch);
    }

    public void click(Player p) {
        play(p, "click", "minecraft:ui.button.click 0.6 1.2");
    }

    public void success(Player p) {
        play(p, "success", "minecraft:entity.experience_orb.pickup 0.8 1.2");
    }

    public void error(Player p) {
        play(p, "error", "minecraft:block.note_block.bass 0.8 0.7");
    }

    public void pickup(Player p) {
        play(p, "pickup", "minecraft:entity.item.pickup 0.5 1.4");
    }

    public void sell(Player p) {
        play(p, "sell", "minecraft:block.note_block.pling 0.7 1.6");
    }
}
