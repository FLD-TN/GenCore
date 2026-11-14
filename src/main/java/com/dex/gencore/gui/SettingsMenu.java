package com.dex.gencore.gui;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** {@code /settings}: confirmation prompts on / off, the menu item of slot 9 on / off (kept forever). */
public final class SettingsMenu extends Gui {

    public static final String NO_MENU_ITEM = "setting.no-menu-item";

    private final GenCorePlugin plugin;

    public SettingsMenu(GenCorePlugin plugin, Player viewer) {
        super(viewer);
        this.plugin = plugin;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    protected int rows() {
        return com.dex.gencore.gui.Layout.menu(gui(), "settings").rows(3);
    }

    @Override
    protected String title() {
        return gui().str("settings.title", "Settings");
    }

    private boolean on(String key) {
        return !plugin.profiles().has(viewer.getUniqueId(), key);
    }

    private void toggle(String key) {
        plugin.profiles().set(viewer.getUniqueId(), key, on(key) ? 1 : null);
        plugin.sounds().click(viewer);
    }

    @Override
    protected void draw() {
        boolean confirm = on(ConfirmMenu.SETTING);
        var l = com.dex.gencore.gui.Layout.menu(gui(), "settings");
        set(l.slot('C'), Icons.of(gui(), confirm ? "settings.confirm-on" : "settings.confirm-off",
                confirm ? Material.LIME_DYE : Material.GRAY_DYE), click -> {
            toggle(ConfirmMenu.SETTING);
            refresh();
        });
        boolean item = on(NO_MENU_ITEM);
        set(l.slot('M'), Icons.of(gui(), item ? "settings.menu-item-on" : "settings.menu-item-off",
                item ? Material.CLOCK : Material.GRAY_DYE), click -> {
            toggle(NO_MENU_ITEM);
            plugin.playerListener().giveMenuItem(viewer);
            refresh();
        });
    }

    /** The command. */
    public static TabExecutor command(GenCorePlugin plugin) {
        return new TabExecutor() {
            @Override
            public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
                if (s instanceof Player p) new SettingsMenu(plugin, p).open();
                else s.sendMessage("Players only");
                return true;
            }

            @Override
            public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] args) {
                return List.of();
            }
        };
    }
}
