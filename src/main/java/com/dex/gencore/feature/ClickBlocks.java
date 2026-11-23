package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.util.BlockPos;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Blocks bound to a command (owner 23/11/2026): an admin looks at a block (an enchanting table, an ender chest...) and
 * runs {@code /ga clickblock set <command>}; a right click on that block then runs the command as the player
 * ({@code enchant} = the enchant menu, {@code pv} = the player vault) instead of the vanilla screen. Kept in
 * {@code data/click-blocks.yml}.
 */
public final class ClickBlocks implements Listener {

    private final GenCorePlugin plugin;
    private final Map<BlockPos, String> bound = new LinkedHashMap<>();

    public ClickBlocks(GenCorePlugin plugin) {
        this.plugin = plugin;
        load();
    }

    private File file() {
        return new File(plugin.getDataFolder(), "data/click-blocks.yml");
    }

    public Map<BlockPos, String> all() {
        return java.util.Collections.unmodifiableMap(bound);
    }

    public String get(Block b) {
        return bound.get(BlockPos.of(b));
    }

    /** Binds a block; the command is stored without its leading slash. */
    public void set(Block b, String command) {
        String c = command.trim();
        while (c.startsWith("/")) c = c.substring(1);
        bound.put(BlockPos.of(b), c);
        save();
    }

    public boolean remove(Block b) {
        boolean had = bound.remove(BlockPos.of(b)) != null;
        if (had) save();
        return had;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND
                || event.getClickedBlock() == null) return;
        String cmd = get(event.getClickedBlock());
        if (cmd == null) return;
        // the vanilla screen never opens, nothing is placed against the block
        event.setCancelled(true);
        Player p = event.getPlayer();
        p.performCommand(cmd.replace("%player%", p.getName()));
    }

    /** A bound block that is broken (by an admin, the map is locked) is unbound. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        remove(event.getBlock());
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        int i = 0;
        for (var e : bound.entrySet()) {
            String k = "b" + i++;
            BlockPos p = e.getKey();
            y.set(k + ".world", p.world());
            y.set(k + ".x", p.x());
            y.set(k + ".y", p.y());
            y.set(k + ".z", p.z());
            y.set(k + ".command", e.getValue());
        }
        try {
            file().getParentFile().mkdirs();
            y.save(file());
        } catch (Exception ex) {
            plugin.getLogger().warning("Could not save click-blocks.yml: " + ex.getMessage());
        }
    }

    private void load() {
        File f = file();
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        for (String k : y.getKeys(false)) {
            String cmd = y.getString(k + ".command", "");
            String w = y.getString(k + ".world", "");
            if (cmd.isEmpty() || w.isEmpty()) continue;
            bound.put(new BlockPos(w, y.getInt(k + ".x"), y.getInt(k + ".y"), y.getInt(k + ".z")), cmd);
        }
    }
}
