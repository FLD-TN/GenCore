package com.dex.gencore.gui;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.util.Heads;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;

/**
 * Pika "Are you sure?" (a hopper): 0 confirm, 2 information, 4 cancel, 1 / 3 gray panes. Used before buying, selling
 * or removing. {@code type} picks the texts ({@code gui.yml confirm.<type>}: buy, upgrade, remove...). Players can turn
 * the prompts off in /settings, then the action runs at once ({@link #ask}).
 */
public final class ConfirmMenu extends Gui {

    public static final String SETTING = "setting.no-confirm";

    private final GenCorePlugin plugin;
    private final String type;
    private final String itemName;
    private final String cost;
    private final Runnable action;
    private final Runnable back;
    private final Runnable abandoned;
    private boolean decided;

    private ConfirmMenu(GenCorePlugin plugin, Player viewer, String type, String itemName, String cost, Runnable action,
                        Runnable back, Runnable abandoned) {
        super(viewer);
        this.plugin = plugin;
        this.type = type;
        this.itemName = itemName;
        this.cost = cost;
        this.action = action;
        this.back = back;
        this.abandoned = abandoned;
    }

    /**
     * Asks before {@code action}. {@code back} reopens the previous menu after a choice ({@code null} = just close),
     * {@code abandoned} runs when the prompt is closed without a choice ({@code null} = nothing).
     */
    public static boolean ask(GenCorePlugin plugin, Player p, String type, String itemName, String cost, Runnable action,
                              Runnable back, Runnable abandoned) {
        if (plugin.profiles().has(p.getUniqueId(), SETTING)) {
            action.run();
            return false;
        }
        new ConfirmMenu(plugin, p, type, itemName, cost, action, back, abandoned).open();
        return true;
    }

    private Cfg gui() {
        return plugin.gui();
    }

    @Override
    protected InventoryType type() {
        return InventoryType.HOPPER;
    }

    @Override
    protected int rows() {
        return 1;
    }

    @Override
    protected String title() {
        return gui().str("confirm.title", "Are you sure?");
    }

    /**
     * YAML 1.1 reads an unquoted {@code yes:} / {@code no:} key as true / false, so Bukkit stores it as
     * {@code confirm.true} / {@code confirm.false}: look for both spellings.
     */
    private String section(String parent, String key) {
        String p = parent + "." + key;
        if (gui().has(p + ".name") || gui().has(p + ".material")) return p;
        String alias = key.equals("yes") ? "true" : key.equals("no") ? "false" : null;
        if (alias != null && (gui().has(parent + "." + alias + ".name") || gui().has(parent + "." + alias + ".material"))) {
            return parent + "." + alias;
        }
        return p;
    }

    private ItemStack button(String key, Material fallback) {
        String base = section("confirm", key);
        String typed = section("confirm." + type, key);
        String path = gui().has(typed + ".name") ? typed : base;
        ItemStack icon = Icons.of(gui(), path, fallback, "item", itemName, "cost", cost);
        String texture = gui().str(base + ".texture", "");
        if (texture.isBlank()) return icon;
        // name / lore / flags on a head first, then only the skin copied onto it (same as turret items):
        // replacing the whole meta lost the name and lore on some clients
        ItemStack head = Icons.of(Material.PLAYER_HEAD, Text.fill(gui().str(path + ".name", ""), "item", itemName, "cost", cost),
                Text.fill(gui().list(path + ".lore"), "item", itemName, "cost", cost));
        Heads.copyTexture(Heads.head(texture, Material.PLAYER_HEAD), head);
        return head;
    }

    @Override
    protected void draw() {
        ItemStack pane = Icons.filler(Icons.material(gui().str("confirm.filler", "GRAY_STAINED_GLASS_PANE"),
                Material.GRAY_STAINED_GLASS_PANE));
        // confirm.layout: 5 letters (hopper): Y yes, I info, N no, . filler
        var l = com.dex.gencore.gui.Layout.of(gui().list("confirm.layout"), 5, 1);
        for (int i = 0; i < 5; i++) set(i, pane, null);
        set(l.slot('Y'), button("yes", Material.LIME_CONCRETE), click -> {
            decided = true;
            action.run();
            if (back != null) back.run();
            else viewer.closeInventory();
        });
        set(l.slot('I'), button("info", Material.YELLOW_CONCRETE), null);
        set(l.slot('N'), button("no", Material.RED_CONCRETE), click -> {
            decided = true;
            plugin.sounds().click(viewer);
            if (back != null) back.run();
            else viewer.closeInventory();
        });
    }

    @Override
    protected void closed() {
        if (!decided && abandoned != null) abandoned.run();
        decided = true;
    }
}
