package com.dex.gencore.menu;

import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * {@code command-tabs.<id>} of menu.yml: a tab icon that closes the menu and runs a command of another plugin
 * ({@code ah}, {@code pv}, {@code crates}...) as the player, or as the console with {@code as-console: true}.
 */
final class CommandTab implements MenuTab {

    private final String id;
    private final Cfg cfg;

    CommandTab(String id, Cfg cfg) {
        this.id = id;
        this.cfg = cfg;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public ItemStack icon(Player viewer) {
        return Icons.of(Icons.material(cfg.str("material", "BOOK"), Material.BOOK), cfg.str("name", id),
                cfg.list("lore"));
    }

    @Override
    public String title(Player viewer) {
        return cfg.str("name", id);
    }

    @Override
    public void render(Player viewer, int page, Pane pane) {
    }

    @Override
    public Runnable direct(Player viewer) {
        String command = cfg.str("command", "");
        if (command.isBlank()) return null;
        boolean console = cfg.bool("as-console", false);
        return () -> {
            String c = Text.fill(command.startsWith("/") ? command.substring(1) : command, "player", viewer.getName());
            if (console) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c);
            else viewer.performCommand(c);
        };
    }
}
