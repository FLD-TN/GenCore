package com.dex.gencore.season;

import com.dex.gencore.GenCorePlugin;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * Owner 06/12/2026: while End of the Week runs (the raid window), every online player sees a boss bar with the time
 * left, so whoever joins knows raids are open. config.yml {@code eotw-bossbar.enabled / color}, text
 * {@code eotw-bossbar} in messages.yml. Runs every second on the main thread.
 */
public final class EotwBar {

    private final GenCorePlugin plugin;
    private BossBar bar;

    public EotwBar(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    public void tick() {
        Season s = plugin.season();
        if (!plugin.cfg().bool("eotw-bossbar.enabled", true) || s.phase() != Season.Phase.EOTW) {
            hide();
            return;
        }
        BossBar.Color color;
        try {
            color = BossBar.Color.valueOf(plugin.cfg().str("eotw-bossbar.color", "PURPLE").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            color = BossBar.Color.PURPLE;
        }
        if (bar == null) bar = BossBar.bossBar(net.kyori.adventure.text.Component.empty(), 1f, color, BossBar.Overlay.PROGRESS);
        bar.color(color);
        boolean forced = Season.forced() != null;
        long left = forced ? 0 : s.untilNextPhase();
        bar.name(plugin.messages().component(forced ? "eotw-bossbar-forced" : "eotw-bossbar", "left", WeekClock.duration(left)));
        bar.progress(forced || s.eotwMs() <= 0 ? 1f : (float) Math.max(0, Math.min(1, (double) left / s.eotwMs())));
        for (Player p : Bukkit.getOnlinePlayers()) p.showBossBar(bar);
    }

    public void hide() {
        if (bar == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
        bar = null;
    }
}
