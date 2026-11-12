package com.dex.gencore.command;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Types;
import com.dex.gencore.season.WeekClock;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.world.Cubes;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /genadmin}: give items, inspect / free cubes, override the week, reload. Messages for staff are plain
 * Vietnamese without the prefix.
 */
public final class AdminCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("give", "cube", "week", "reload", "menuitem", "shield", "reset", "season", "help");
    private static final List<String> GIVE = List.of("gen", "pickaxe", "core", "beacon", "block", "drop", "turret", "bomb", "totem",
            "tactical", "offlinetoken");

    private final GenCorePlugin plugin;

    public AdminCommand(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender s, String text) {
        s.sendMessage(com.dex.gencore.util.Text.color(text));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("gencore.admin")) {
            plugin.messages().send(sender, "no-permission");
            return true;
        }
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "give" -> give(sender, args);
            case "cube" -> cube(sender, args);
            case "week" -> week(sender, args);
            case "shield" -> shield(sender, args);
            case "reset" -> {
                if (args.length < 2 || !args[1].equalsIgnoreCase("confirm")) {
                    say(sender, "&#FFD166(!) Reset map ngay: máy về kho, xoá base, khôi phục world, restart. "
                            + "Gõ &e/genadmin reset confirm");
                } else {
                    plugin.resetService().reset(false);
                    say(sender, "&#7CFC9A✔ Đã reset map");
                }
            }
            case "season" -> {
                if (args.length < 3 || !args[1].equalsIgnoreCase("end") || !args[2].equalsIgnoreCase("confirm")) {
                    say(sender, "&#FFD166(!) Kết thúc mùa: xoá toàn bộ dữ liệu GenCore (cả kho máy), chạy "
                            + "season-end-commands, khôi phục world. Gõ &e/genadmin season end confirm");
                    say(sender, "&7&l•&r&7 Phase: &f" + plugin.season().phase() + " &7- tuần &f" + plugin.week().week());
                } else {
                    plugin.resetService().reset(true);
                    say(sender, "&#7CFC9A✔ Đã kết thúc mùa");
                }
            }
            case "reload" -> {
                boolean ok = plugin.reload();
                say(sender, ok ? "&#7CFC9A✔ Đã nạp lại GenCore" : "&#FF6B6B✘ Lỗi cấu hình, xem console (giữ bản cũ)");
            }
            case "menuitem" -> {
                Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : sender instanceof Player p ? p : null;
                if (target == null) say(sender, "&#FF6B6B✘ Không tìm thấy người chơi");
                else {
                    plugin.playerListener().giveMenuItem(target);
                    say(sender, "&#7CFC9A✔ Đã phát item menu cho &f" + target.getName());
                }
            }
            default -> help(sender, label);
        }
        return true;
    }

    private void help(CommandSender s, String label) {
        say(s, "&#FFD166GenCore &7- lệnh quản trị");
        say(s, "&e/" + label + " give <người> gen <id> [độ bền] &7- phát máy");
        say(s, "&e/" + label + " give <người> pickaxe <id> &7| &ecore &7| &ebeacon <personal|clan>");
        say(s, "&e/" + label + " give <người> block <id> [số] &7| &edrop <id máy> [số]");
        say(s, "&e/" + label + " cube info &7| &ecube unclaim &7- cube đang đứng");
        say(s, "&e/" + label + " week &7| &eweek set <n> &7| &eweek auto");
        say(s, "&e/" + label + " menuitem [người] &7- phát lại item menu");
        say(s, "&e/" + label + " give <người> turret|bomb|totem|tactical <id> [số] &7| &eofflinetoken [số]");
        say(s, "&e/" + label + " shield <người trong clan> <giờ|off> &7- bật / tắt shield của clan");
        say(s, "&e/" + label + " reset confirm &7- reset map ngay");
        say(s, "&e/" + label + " season end confirm &7- kết thúc mùa");
        say(s, "&e/" + label + " reload");
    }

    private void give(CommandSender s, String[] a) {
        if (a.length < 3) {
            say(s, "&#FF6B6B✘ /genadmin give <người> <gen|pickaxe|core|beacon|block|drop> ...");
            return;
        }
        Player target = Bukkit.getPlayerExact(a[1]);
        if (target == null) {
            say(s, "&#FF6B6B✘ Người chơi không online: &f" + a[1]);
            return;
        }
        String what = a[2].toLowerCase(Locale.ROOT);
        String id = a.length > 3 ? a[3] : null;
        int n = a.length > 4 ? parse(a[4], 1) : 1;
        ItemStack item = switch (what) {
            case "gen" -> {
                Types.Generator g = plugin.types().generator(id);
                yield g == null ? null : plugin.items().generator(g, a.length > 4 ? n : g.durability());
            }
            case "pickaxe" -> {
                Types.Pickaxe p = plugin.types().pickaxe(id);
                yield p == null ? null : plugin.items().pickaxe(p);
            }
            case "core" -> plugin.items().core();
            case "beacon" -> "clan".equalsIgnoreCase(id) ? plugin.items().clanBeacon() : plugin.items().personalBeacon();
            case "block" -> {
                Types.Protection p = plugin.types().protection(id);
                yield p == null ? null : plugin.items().protection(p, Math.max(1, Math.min(64, n)));
            }
            case "drop" -> {
                Types.Generator g = plugin.types().generator(id);
                yield g == null ? null : plugin.items().drop(g, Math.max(1, Math.min(64, n)));
            }
            case "turret" -> {
                var t = plugin.items().extras().turret(id);
                yield t == null ? null : plugin.items().turret(t);
            }
            case "bomb" -> {
                var b = plugin.items().extras().bomb(id);
                yield b == null ? null : plugin.items().bomb(b, Math.max(1, Math.min(64, n)));
            }
            case "totem" -> {
                var t = plugin.items().extras().totem(id);
                yield t == null ? null : plugin.items().totem(t, Math.max(1, Math.min(64, n)));
            }
            case "tactical" -> {
                var t = plugin.items().extras().tactical(id);
                yield t == null ? null : plugin.items().tactical(t, Math.max(1, Math.min(64, n)));
            }
            case "offlinetoken" -> plugin.items().offlineToken(Math.max(1, Math.min(64, id == null ? 1 : parse(id, 1))));
            default -> null;
        };
        if (item == null) {
            say(s, "&#FF6B6B✘ Không có vật phẩm đó (kiểm tra id trong file yml)");
            return;
        }
        for (ItemStack left : target.getInventory().addItem(item).values()) {
            target.getWorld().dropItemNaturally(target.getLocation(), left);
        }
        say(s, "&#7CFC9A✔ Đã phát &f" + what + (id == null ? "" : " " + id) + " &#7CFC9Acho &f" + target.getName());
    }

    private void shield(CommandSender s, String[] a) {
        if (a.length < 3) {
            say(s, "&#FF6B6B✘ /genadmin shield <người trong clan> <giờ|off>");
            return;
        }
        Player target = Bukkit.getPlayerExact(a[1]);
        java.util.UUID clan = target == null ? null : plugin.clans().clanOf(target.getUniqueId());
        if (clan == null) {
            say(s, "&#FF6B6B✘ Người chơi không online hoặc không có clan");
            return;
        }
        long cooldown = (long) (plugin.more().shieldCooldownHours() * 3_600_000L);
        if (a[2].equalsIgnoreCase("off")) {
            plugin.shields().stop(clan, cooldown);
            say(s, "&#7CFC9A✔ Đã tắt shield của " + plugin.clans().name(clan));
            return;
        }
        int hours = parse(a[2], 0);
        if (hours <= 0) {
            say(s, "&#FF6B6B✘ Số giờ không hợp lệ");
            return;
        }
        plugin.shields().start(clan, hours * 3_600_000L, cooldown);
        say(s, "&#7CFC9A✔ Bật shield " + hours + " giờ cho " + plugin.clans().name(clan));
    }

    private void cube(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) {
            say(s, "&#FF6B6B✘ Lệnh này dùng trong game");
            return;
        }
        CubePos cube = BlockPos.of(p.getLocation()).cube();
        Cubes.Claim claim = plugin.cubes().claim(cube);
        String act = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "info";
        if (act.equals("unclaim")) {
            if (claim == null) say(s, "&#FF6B6B✘ Cube này chưa có chủ");
            else {
                plugin.cubeService().remove(claim, true);
                say(s, "&#7CFC9A✔ Đã gỡ chủ cube &f" + cube.text());
            }
            return;
        }
        say(s, "&#FFD166Cube &f" + cube.text() + " &7(" + cube.world() + ")");
        say(s, "&7&l•&r&7 Chủ: &f" + (claim == null ? "chưa có" : plugin.clans().name(claim.clan())));
        if (claim != null) say(s, "&7&l•&r&7 Lõi: &f" + claim.core().text());
        say(s, "&7&l•&r&7 Máy: &f" + plugin.gens().countIn(cube) + "&7/&f" + plugin.settings().gensPerCube());
        say(s, "&7&l•&r&7 Gần spawn: &f" + plugin.rules().cubeNearSpawn(cube) + " &7- Trong map: &f"
                + plugin.rules().cubeInsideMap(cube));
    }

    private void week(CommandSender s, String[] a) {
        WeekClock w = plugin.week();
        if (a.length >= 3 && a[1].equalsIgnoreCase("set")) {
            int n = parse(a[2], 0);
            if (n < 1) {
                say(s, "&#FF6B6B✘ Tuần phải từ 1 trở lên");
                return;
            }
            w.override(n);
            plugin.db().saveKv("week-override", String.valueOf(n));
            say(s, "&#7CFC9A✔ Đặt tuần hiện tại = &f" + n + " &7(/genadmin week auto để trả về tự động)");
            return;
        }
        if (a.length >= 2 && a[1].equalsIgnoreCase("auto")) {
            w.override(0);
            plugin.db().saveKv("week-override", "0");
            say(s, "&#7CFC9A✔ Tuần tính tự động lại: &f" + w.week());
            return;
        }
        say(s, "&#FFD166Tuần hiện tại: &f" + w.week() + (w.override() > 0 ? " &7(đặt tay)" : ""));
        say(s, "&7&l•&r&7 Sang tuần mới sau: &f" + WeekClock.duration(w.untilNextWeek()));
    }

    private static int parse(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] a) {
        if (!sender.hasPermission("gencore.admin")) return List.of();
        if (a.length == 1) return filter(SUBS, a[0]);
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("give")) {
            if (a.length == 2) {
                List<String> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
                return filter(names, a[1]);
            }
            if (a.length == 3) return filter(GIVE, a[2]);
            if (a.length == 4) {
                List<String> ids = new ArrayList<>();
                switch (a[2].toLowerCase(Locale.ROOT)) {
                    case "gen", "drop" -> plugin.types().generators().forEach(g -> ids.add(g.id()));
                    case "pickaxe" -> plugin.types().pickaxes().forEach(p -> ids.add(p.id()));
                    case "block" -> plugin.types().protections().forEach(p -> ids.add(p.id()));
                    case "beacon" -> ids.addAll(List.of("personal", "clan"));
                    case "turret" -> plugin.items().extras().turrets().forEach(t -> ids.add(t.id()));
                    case "bomb" -> plugin.items().extras().bombs().forEach(b -> ids.add(b.id()));
                    case "totem" -> plugin.items().extras().totems().forEach(t -> ids.add(t.id()));
                    case "tactical" -> plugin.items().extras().tacticals().forEach(t -> ids.add(t.id()));
                    default -> {
                    }
                }
                return filter(ids, a[3]);
            }
        }
        if (sub.equals("cube") && a.length == 2) return filter(List.of("info", "unclaim"), a[1]);
        if (sub.equals("week") && a.length == 2) return filter(List.of("set", "auto"), a[1]);
        return List.of();
    }

    private static List<String> filter(List<String> all, String prefix) {
        List<String> out = new ArrayList<>();
        for (String s : all) if (s.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) out.add(s);
        return out;
    }
}
