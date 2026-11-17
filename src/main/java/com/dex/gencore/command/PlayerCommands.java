package com.dex.gencore.command;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.world.Cubes;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** {@code /menu}, {@code /gens}, {@code /genshop}, {@code /cube}. */
public final class PlayerCommands implements TabExecutor {

    private final GenCorePlugin plugin;

    public PlayerCommands(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            plugin.messages().send(sender, "player-only");
            return true;
        }
        switch (command.getName().toLowerCase()) {
            case "menu" -> plugin.menus().open(p);
            case "items" -> {
                if (!plugin.menus().openTab(p, "library")) plugin.menus().open(p);
            }
            case "genshop" -> {
                String first = plugin.menuCfg().str("shop-command-tab", "shop:generators");
                if (!plugin.menus().openTab(p, first)) plugin.menus().open(p);
            }
            case "cube" -> cube(p);
            case "offline" -> {
                if (!plugin.offline().open(p)) plugin.messages().send(p, "offline-none");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void cube(Player p) {
        BlockPos pos = BlockPos.of(p.getLocation());
        CubePos cube = pos.cube();
        if (!plugin.rules().isBaseWorld(pos.world())) {
            plugin.messages().send(p, "cube-info-world");
            return;
        }
        Cubes.Claim claim = plugin.cubes().claim(cube);
        int gens = plugin.gens().countIn(cube);
        if (claim == null) {
            com.dex.gencore.config.MapArea.Area area = plugin.rules().cubeNearArea(cube);
            String why = plugin.rules().cubeNearSpawn(cube) ? "cube-info-spawn" : area != null ? "cube-info-area"
                    : !plugin.rules().cubeInsideMap(cube) ? "cube-info-border"
                    : plugin.cfg().bool("core.deny-unbreakable-cubes", true) && plugin.cubeService().hasUnbreakable(cube)
                    ? "cube-info-unbreakable" : "cube-info-free";
            plugin.messages().send(p, why, "x", cube.minX(), "y", cube.minY(), "z", cube.minZ(), "gens", gens,
                    "name", area == null ? "" : area.name());
            return;
        }
        plugin.messages().send(p, "cube-info-claimed", "x", cube.minX(), "y", cube.minY(), "z", cube.minZ(),
                "clan", plugin.clans().name(claim.clan()), "gens", gens, "max", plugin.settings().gensPerCube(),
                "core", claim.core().text());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return List.of();
    }
}
