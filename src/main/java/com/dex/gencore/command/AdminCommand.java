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

    private static final List<String> SUBS = List.of("give", "cube", "week", "reload", "menuitem", "shield", "reset", "season", "help",
            "phase", "stat", "souls", "playtime", "clickblock", "buffclean");
    private static final List<String> GIVE = List.of("gen", "pickaxe", "core", "beacon", "block", "drop", "turret", "bomb", "buff",
            "tactical", "offlinetoken", "offlineupgrade", "enchantbook");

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
            case "phase" -> phase(sender, args);
            case "stat" -> stat(sender, args);
            case "souls" -> souls(sender, args);
            case "playtime" -> playtime(sender, args);
            case "clickblock" -> clickBlock(sender, args);
            case "buffclean" -> buffClean(sender, args);
            case "reset" -> {
                if (args.length < 2 || !args[1].equalsIgnoreCase("confirm")) {
                    say(sender, "&#FFD166(!) Reset map ngay: xoá base, lõi, Generators đang đặt; có GenMap thì sinh lại map tại chỗ, "
                            + "không có thì thay world bằng bản mẫu + restart. Gõ &e/genadmin reset confirm");
                } else {
                    plugin.resetService().reset(false);
                    say(sender, "&#7CFC9A✔ Đã reset map");
                }
            }
            case "resetday" -> resetDay(sender, args);
            case "season" -> {
                if (args.length < 3 || !args[1].equalsIgnoreCase("end") || !args[2].equalsIgnoreCase("confirm")) {
                    say(sender, "&#FFD166(!) Kết thúc mùa: xoá toàn bộ dữ liệu GenCore (cả kho Generators), chạy "
                            + "season-end-commands, khôi phục world. Gõ &e/genadmin season end confirm");
                    say(sender, "&7&l◦&7 Phase: &f" + plugin.season().phase() + " &7- tuần &f" + plugin.week().week());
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
        say(s, "&e/" + label + " give <người> gen <id> [số lượng] [độ bền] &7- phát Generators");
        say(s, "&e/" + label + " give <người> pickaxe <id> &7| &ecore &7| &ebeacon <personal|clan>");
        say(s, "&e/" + label + " give <người> block <id> [số] &7| &edrop <id Generators> [số]");
        say(s, "&e/" + label + " cube info &7| &ecube unclaim &7- cube đang đứng");
        say(s, "&e/" + label + " week &7| &eweek set <n> &7| &eweek auto");
        say(s, "&e/" + label + " menuitem [người] &7- phát lại item menu");
        say(s, "&e/" + label + " give <người> turret|bomb|buff|tactical|enchantbook <id> [số] &7| &eofflinetoken [số] &7| &eofflineupgrade [số]");
        say(s, "&e/" + label + " shield <người trong clan> <giờ|off> &7- bật / tắt shield của clan");
        say(s, "&e/" + label + " reset confirm &7- reset map ngay");
        say(s, "&e/" + label + " resetday &7| &eresetday test <phút> &7| &eresetday stop &7- lịch / thử ngày làm mới map");
        say(s, "&e/" + label + " season end confirm &7- kết thúc mùa");
        say(s, "&e/" + label + " phase <peace|pvp|eotw|ended|auto> &7- ép pha của tuần (test)");
        say(s, "&e/" + label + " stat <người> [key] [set|give|take] [số] &7- thống kê (kills, deaths...)");
        say(s, "&e/" + label + " souls <người> [set|give|take] [số]");
        say(s, "&e/" + label + " buffclean [bán kính] &7- xoá hình Buff ảo quanh bạn (không ghi = cả server)");
        say(s, "&e/" + label + " playtime <người> [set|give|take] [phút] &7- giờ chơi mùa này (Playtime Rewards)");
        say(s, "&e/" + label + " clickblock set <lệnh> &7| &eremove &7| &elist &7- block đang nhìn mở lệnh khi chuột phải");
        say(s, "&e/" + label + " reload");
    }

    /** /ga resetday [test <minutes> | stop]: the next map reset, map readiness, a test of the reset day. */
    private void resetDay(CommandSender s, String[] a) {
        var rs = plugin.resetService();
        String op = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (op.equals("test")) {
            int minutes;
            try {
                minutes = a.length > 2 ? Integer.parseInt(a[2]) : 15;
            } catch (NumberFormatException ex) {
                minutes = 15;
            }
            if (a.length < 4 || !a[3].equalsIgnoreCase("confirm")) {
                say(s, "&#FFD166(!) Thử ngày làm mới map trong &f" + Math.max(2, minutes) + " phút&#FFD166: bossbar, thông báo,"
                        + " 1 phút cuối về spawn + kick + whitelist, rồi chốt top THỬ (không trao gì) và làm mới map THẬT"
                        + " (Generators về /mail). Gõ &e/genadmin resetday test " + minutes + " confirm");
                return;
            }
            String err = rs.startTest(minutes);
            say(s, err == null ? "&#7CFC9A✔ Bắt đầu thử: làm mới map sau &f" + Math.max(2, minutes) + " phút &7(/genadmin resetday stop để huỷ)"
                    : "&#FF6B6B✘ " + err);
            return;
        }
        if (op.equals("stop")) {
            rs.stopTest();
            say(s, "&#7CFC9A✔ Đã dừng thử, server mở lại nếu đang đóng");
            return;
        }
        var season = plugin.season();
        var clock = season.clock();
        int week = clock.week();
        int every = Math.max(1, plugin.cfg().integer("weekly-reset.every-weeks", 2));
        int next = week + 1;
        while ((next - 1) % every != 0) next++;
        long at = clock.startMs() + (long) (next - 1) * WeekClock.WEEK_MS;
        java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("EEEE dd/MM/yyyy HH:mm",
                new Locale("vi", "VN"));
        say(s, "&#FFD166Làm mới map");
        say(s, "&7&l◦&7 Bật: " + (plugin.more().resetEnabled() ? "&acó" : "&ckhông &7(weekly-reset.enabled)")
                + " &7- mỗi &f" + every + " &7tuần");
        say(s, "&7&l◦&7 Tuần hiện tại: &f" + week + " &7(" + season.phase() + ")");
        say(s, "&7&l◦&7 Lần tới: &fsang tuần " + next + " &7- &f" + java.time.Instant.ofEpochMilli(at).atZone(clock.zone()).format(f));
        String why = rs.mapNotReady();
        say(s, "&7&l◦&7 Map mới: " + (why == null ? "&asẵn sàng" : "&c" + why));
        say(s, "&7&l◦&7 Server: " + (rs.locked() ? "&cđang đóng (whitelist)" : "&amở"));
        if (rs.testRunning()) say(s, "&7&l◦&7 Đang thử: còn &f" + WeekClock.duration(rs.testLeft()));
    }

    /** /ga clickblock set <command> | remove | list: the block looked at runs a command for the player who clicks it. */
    private void clickBlock(CommandSender s, String[] a) {
        String op = a.length >= 2 ? a[1].toLowerCase(Locale.ROOT) : "";
        var cb = plugin.clickBlocks();
        if (op.equals("list")) {
            if (cb.all().isEmpty()) {
                say(s, "&7Chưa có block nào được gán lệnh");
                return;
            }
            say(s, "&#FFD166Block gán lệnh &7(" + cb.all().size() + ")");
            cb.all().forEach((pos, cmd) -> say(s, "&7&l◦&7 " + pos.world() + " " + pos.x() + " " + pos.y() + " " + pos.z()
                    + " &8- &f/" + cmd));
            return;
        }
        if (!(s instanceof Player p)) {
            say(s, "&#FF6B6B✘ Chỉ dùng trong game (nhìn vào block)");
            return;
        }
        org.bukkit.block.Block b = p.getTargetBlockExact(6);
        if (b == null || b.getType().isAir()) {
            say(s, "&#FF6B6B✘ Hãy nhìn vào 1 block (trong 6 block)");
            return;
        }
        String where = b.getType().name().toLowerCase(Locale.ROOT) + " &7(" + b.getX() + " " + b.getY() + " " + b.getZ() + ")";
        switch (op) {
            case "set" -> {
                if (a.length < 3) {
                    say(s, "&#FF6B6B✘ /genadmin clickblock set <lệnh>  &7vd. enchant, pv");
                    return;
                }
                String cmd = String.join(" ", java.util.Arrays.copyOfRange(a, 2, a.length));
                cb.set(b, cmd);
                say(s, "&#7CFC9A✔ Đã gán &f" + where + " &#7CFC9A-> &f/" + cb.get(b));
            }
            case "remove" -> say(s, cb.remove(b) ? "&#7CFC9A✔ Đã bỏ lệnh của &f" + where
                    : "&#FF6B6B✘ Block này chưa được gán lệnh");
            default -> say(s, "&#FF6B6B✘ /genadmin clickblock set <lệnh> | remove | list");
        }
    }

    // ------------------------------------------------------------------ test / admin values

    private void phase(CommandSender s, String[] a) {
        com.dex.gencore.season.Season se = plugin.season();
        if (a.length >= 2) {
            String v = a[1].toUpperCase(Locale.ROOT);
            if (v.equals("AUTO")) {
                com.dex.gencore.season.Season.force(null);
                plugin.db().saveKv("phase-override", "");
            } else {
                try {
                    com.dex.gencore.season.Season.Phase p = com.dex.gencore.season.Season.Phase.valueOf(v);
                    com.dex.gencore.season.Season.force(p);
                    plugin.db().saveKv("phase-override", p.name());
                } catch (IllegalArgumentException ex) {
                    say(s, "&#FF6B6B✘ /genadmin phase <peace|pvp|eotw|ended|auto>");
                    return;
                }
            }
        }
        com.dex.gencore.season.Season.Phase forced = com.dex.gencore.season.Season.forced();
        say(s, "&#FFD166Pha hiện tại: &f" + se.phase() + (forced != null ? " &7(ép tay - /genadmin phase auto để trả lại)" : ""));
        say(s, "&7&l◦&7 PvP: &f" + se.pvp() + " &7&l◦&7 Raid: &f" + se.raids() + " &7&l◦&7 Block thủ / shield / turret bảo vệ: &f"
                + se.defenses());
        if (forced == null) say(s, "&7&l◦&7 Đổi pha sau: &f" + WeekClock.duration(se.untilNextPhase()));
    }

    /** {@code set|give|take} on a number; {@code null} = invalid. */
    private static Double change(String op, double cur, double n) {
        return switch (op.toLowerCase(Locale.ROOT)) {
            case "set" -> n;
            case "give", "add" -> cur + n;
            case "take", "remove" -> Math.max(0, cur - n);
            default -> null;
        };
    }

    private org.bukkit.OfflinePlayer target(CommandSender s, String name) {
        org.bukkit.OfflinePlayer p = Bukkit.getPlayerExact(name);
        if (p == null) p = Bukkit.getOfflinePlayerIfCached(name);
        if (p == null) say(s, "&#FF6B6B✘ Không tìm thấy người chơi: &f" + name);
        return p;
    }

    private static double num(String v) {
        try {
            return Double.parseDouble(v.replace(",", "."));
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private void stat(CommandSender s, String[] a) {
        if (a.length < 2) {
            say(s, "&#FF6B6B✘ /genadmin stat <người> [key] [set|give|take] [số]");
            return;
        }
        org.bukkit.OfflinePlayer t = target(s, a[1]);
        if (t == null) return;
        java.util.UUID u = t.getUniqueId();
        if (a.length == 2) {
            say(s, "&#FFD166Thống kê của &f" + t.getName() + "&#FFD166:");
            for (String k : List.of("kills", "deaths", "highest-killstreak", "playtime", "money-earned", "drops-sold",
                    "souls-earned", "koth-joined", "koth-won", "stronghold-joined", "stronghold-won", "outpost-seconds",
                    "duels-fought", "duels-won", "daily-completed", "highest-daily-streak", "bounty-kills",
                    "bounty-collected", "flips-played", "flips-won", "bombs-thrown", "tactical-used", "votes")) {
                say(s, "&7&l◦&7 " + k + ": &f" + com.dex.gencore.util.Numbers.format(plugin.stats().get(u, k)));
            }
            double k = plugin.stats().get(u, "kills");
            double d = plugin.stats().get(u, "deaths");
            say(s, "&7&l◦&7 KDR: &f" + com.dex.gencore.util.Numbers.format(d <= 0 ? k : Math.round(k / d * 100) / 100.0)
                    + " &7(= kills / deaths, chỉnh kills / deaths để đổi)");
            return;
        }
        String key = a[2];
        if (a.length < 5) {
            say(s, "&7&l◦&7 " + key + " của &f" + t.getName() + "&7: &f"
                    + com.dex.gencore.util.Numbers.format(plugin.stats().get(u, key)));
            return;
        }
        double n = num(a[4]);
        Double v = Double.isNaN(n) ? null : change(a[3], plugin.stats().get(u, key), n);
        if (v == null) {
            say(s, "&#FF6B6B✘ /genadmin stat <người> <key> <set|give|take> <số>");
            return;
        }
        plugin.stats().set(u, key, v);
        say(s, "&#7CFC9A✔ " + key + " của &f" + t.getName() + " &#7CFC9A= &f" + com.dex.gencore.util.Numbers.format(v));
    }

    private void souls(CommandSender s, String[] a) {
        if (a.length < 2) {
            say(s, "&#FF6B6B✘ /genadmin souls <người> [set|give|take] [số]");
            return;
        }
        org.bukkit.OfflinePlayer t = target(s, a[1]);
        if (t == null) return;
        java.util.UUID u = t.getUniqueId();
        long cur = plugin.souls().souls(u);
        if (a.length >= 4) {
            double n = num(a[3]);
            Double v = Double.isNaN(n) ? null : change(a[2], cur, n);
            if (v == null) {
                say(s, "&#FF6B6B✘ /genadmin souls <người> <set|give|take> <số>");
                return;
            }
            plugin.playerData().set(u, com.dex.gencore.feature.Souls.SOULS, Math.round(v));
            cur = Math.round(v);
        }
        say(s, "&#7CFC9ASouls của &f" + t.getName() + "&#7CFC9A: &f" + cur);
    }

    private void playtime(CommandSender s, String[] a) {
        if (com.dex.gencore.api.GenMenuApi.playtimeProvider() != null) {
            say(s, "&#FFD166(!) Thời gian chơi do GenPlayTime quản lý: dùng &f/gpt check|set|add|take|reset <người>");
            return;
        }
        if (a.length < 2) {
            say(s, "&#FF6B6B✘ /genadmin playtime <người> [set|give|take] [phút]");
            return;
        }
        org.bukkit.OfflinePlayer t = target(s, a[1]);
        if (t == null) return;
        java.util.UUID u = t.getUniqueId();
        String key = com.dex.gencore.feature.Playtime.SECONDS;
        long cur = plugin.playerData().getLong(u, key, 0);
        if (a.length >= 4) {
            double n = num(a[3]);
            Double v = Double.isNaN(n) ? null : change(a[2], cur, n * 60);
            if (v == null) {
                say(s, "&#FF6B6B✘ /genadmin playtime <người> <set|give|take> <phút>");
                return;
            }
            cur = Math.round(v);
            plugin.playerData().set(u, key, cur);
            if (a[2].equalsIgnoreCase("set") && n == 0) {
                plugin.playerData().set(u, com.dex.gencore.feature.Playtime.CLAIMED, 0);
            }
        }
        say(s, "&#7CFC9AGiờ chơi mùa này của &f" + t.getName() + "&#7CFC9A: &f" + WeekClock.duration(cur * 1000)
                + " &7(set 0 = nhận lại thưởng từ đầu)");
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
                // gen <id> [amount] [durability]: the number after the id is how many (rewards: "gen coal 2")
                yield g == null ? null : plugin.items().generator(g,
                        a.length > 5 ? Math.max(1, Math.min(g.durability(), parse(a[5], g.durability()))) : g.durability());
            }
            case "pickaxe" -> {
                Types.Pickaxe p = plugin.types().pickaxe(id);
                yield p == null ? null : plugin.items().pickaxe(p);
            }
            case "core" -> plugin.items().core();
            case "beacon" -> plugin.items().personalBeacon();
            case "block" -> {
                Types.Protection p = plugin.types().protection(id);
                yield p == null ? null : plugin.items().protection(p, Math.max(1, Math.min(64, n)));
            }
            case "drop" -> {
                Types.Generator g = plugin.types().generator(id);
                Types.SpecialDrop d = g == null ? plugin.types().specialDrop(id) : null;
                yield g != null ? plugin.items().drop(g, Math.max(1, Math.min(64, n)))
                        : d != null ? plugin.items().specialDrop(d, Math.max(1, Math.min(64, n))) : null;
            }
            case "turret" -> {
                var t = plugin.items().extras().turret(id);
                yield t == null ? null : plugin.items().turret(t);
            }
            case "bomb" -> {
                var b = plugin.items().extras().bomb(id);
                yield b == null ? null : plugin.items().bomb(b, Math.max(1, Math.min(64, n)));
            }
            case "buff", "totem" -> {
                var t = plugin.items().extras().totem(id);
                yield t == null ? null : plugin.items().totem(t, Math.max(1, Math.min(64, n)));
            }
            case "tactical" -> {
                var t = plugin.items().extras().tactical(id);
                yield t == null ? null : plugin.items().tactical(t, Math.max(1, Math.min(64, n)));
            }
            case "offlinetoken" -> plugin.items().offlineToken(Math.max(1, Math.min(64, id == null ? 1 : parse(id, 1))));
            case "offlineupgrade" -> plugin.items().offlineUpgrade(Math.max(1, Math.min(64, id == null ? 1 : parse(id, 1))));
            case "enchantbook" -> {
                var rules = com.dex.gencore.api.GenMenuApi.enchantRules();
                String key = id == null ? null : id.toLowerCase(Locale.ROOT);
                yield rules == null || key == null || rules.highestLevel(key) <= 0 ? null
                        : plugin.items().enchantBook(key, Math.max(1, Math.min(64, n)));
            }
            default -> null;
        };
        if (item == null) {
            say(s, "&#FF6B6B✘ Không có vật phẩm đó (kiểm tra id trong file yml)");
            return;
        }
        // one-piece items (generators, turrets, pickaxes, cores, beacons): the amount is a number of copies
        int copies = switch (what) {
            case "gen", "turret", "pickaxe", "core", "beacon" -> Math.max(1, Math.min(64, n));
            default -> 1;
        };
        for (int i = 0; i < copies; i++) {
            for (ItemStack left : target.getInventory().addItem(item.clone()).values()) {
                target.getWorld().dropItemNaturally(target.getLocation(), left);
            }
        }
        say(s, "&#7CFC9A✔ Đã phát &f" + (copies > 1 ? copies + "x " : "") + what + (id == null ? "" : " " + id)
                + " &#7CFC9Acho &f" + target.getName());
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
        say(s, "&7&l◦&7 Chủ: &f" + (claim == null ? "chưa có" : plugin.clans().name(claim.clan())));
        if (claim != null) say(s, "&7&l◦&7 Lõi: &f" + claim.core().text());
        say(s, "&7&l◦&7 Generators: &f" + plugin.gens().countIn(cube) + "&7/&f" + plugin.settings().gensPerCube());
        com.dex.gencore.config.MapArea.Area area = plugin.rules().cubeNearArea(cube);
        say(s, "&7&l◦&7 Gần spawn: &f" + plugin.rules().cubeNearSpawn(cube) + " &7- Trong map: &f"
                + plugin.rules().cubeInsideMap(cube) + " &7- Khu cấm xây: &f" + (area == null ? "không" : area.name()));
        say(s, "&7&l◦&7 Cube: &f" + cube.minX() + " " + cube.minY() + " " + cube.minZ() + " &7đến &f" + (cube.minX() + 15)
                + " " + (cube.minY() + 15) + " " + (cube.minZ() + 15));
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
        say(s, "&7&l◦&7 Sang tuần mới sau: &f" + WeekClock.duration(w.untilNextWeek()));
    }

    /** Removes ghost Buff heads / labels: around the player (radius, default 32) or in every world. */
    private void buffClean(CommandSender s, String[] args) {
        if (plugin.placedTotems() == null) return;
        if (s instanceof Player p && args.length > 1) {
            int r = Math.max(1, Math.min(256, parse(args[1], 32)));
            int n = plugin.placedTotems().sweep(p.getLocation(), r);
            say(s, "&#7CFC9A✔ Đã xoá &f" + n + " &#7CFC9Ahình Buff ảo trong bán kính &f" + r + " &#7CFC9Ablock");
        } else {
            int n = plugin.placedTotems().sweep(null, 0);
            say(s, "&#7CFC9A✔ Đã xoá &f" + n + " &#7CFC9Ahình Buff ảo trên toàn server");
        }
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
        if (sub.equals("clickblock")) {
            if (a.length == 2) return filter(List.of("set", "remove", "list"), a[1]);
            if (a.length == 3 && a[1].equalsIgnoreCase("set")) return filter(List.of("enchant", "pv"), a[2]);
            return List.of();
        }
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
                    case "gen" -> plugin.types().generators().forEach(g -> ids.add(g.id()));
                    case "drop" -> {
                        plugin.types().generators().forEach(g -> ids.add(g.id()));
                        plugin.types().specialDrops().forEach(d -> ids.add(d.id()));
                    }
                    case "pickaxe" -> plugin.types().pickaxes().forEach(p -> ids.add(p.id()));
                    case "block" -> plugin.types().protections().forEach(p -> ids.add(p.id()));
                    case "beacon" -> ids.add("personal");
                    case "turret" -> plugin.items().extras().turrets().forEach(t -> ids.add(t.id()));
                    case "bomb" -> plugin.items().extras().bombs().forEach(b -> ids.add(b.id()));
                    case "buff", "totem" -> plugin.items().extras().totems().forEach(t -> ids.add(t.id()));
                    case "tactical" -> plugin.items().extras().tacticals().forEach(t -> ids.add(t.id()));
                    case "enchantbook" -> {
                        var rules = com.dex.gencore.api.GenMenuApi.enchantRules();
                        if (rules != null) ids.addAll(rules.enchantKeys());
                    }
                    default -> {
                    }
                }
                return filter(ids, a[3]);
            }
        }
        if (sub.equals("cube") && a.length == 2) return filter(List.of("info", "unclaim"), a[1]);
        if (sub.equals("week") && a.length == 2) return filter(List.of("set", "auto"), a[1]);
        if (sub.equals("phase") && a.length == 2) return filter(List.of("peace", "pvp", "eotw", "ended", "auto"), a[1]);
        if (List.of("stat", "souls", "playtime").contains(sub)) {
            if (a.length == 2) {
                List<String> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
                return filter(names, a[1]);
            }
            if (sub.equals("stat") && a.length == 3) {
                return filter(List.of("kills", "deaths", "highest-killstreak", "playtime", "money-earned", "drops-sold",
                        "koth-won", "stronghold-won", "outpost-seconds", "duels-won", "bounty-kills", "votes"), a[2]);
            }
            if ((sub.equals("stat") && a.length == 4) || (!sub.equals("stat") && a.length == 3)) {
                return filter(List.of("set", "give", "take"), a[a.length - 1]);
            }
        }
        return List.of();
    }

    private static List<String> filter(List<String> all, String prefix) {
        List<String> out = new ArrayList<>();
        for (String s : all) if (s.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) out.add(s);
        return out;
    }
}
