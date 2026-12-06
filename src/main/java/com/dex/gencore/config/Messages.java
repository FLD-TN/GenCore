package com.dex.gencore.config;

import com.dex.gencore.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.List;

/**
 * {@code messages.yml}: chat lines ({@code key: 'text'} or a list), with {@code %placeholders%}. A key with an empty
 * text is not sent. {@code prefix} goes before every chat line unless the key is listed in {@code no-prefix}.
 */
public final class Messages {

    /** The GenPvP prefix: default of every plugin's {@code prefix}. */
    public static final String DEFAULT_PREFIX = "&8(&#E09A00&lG&#E6AA1C&le&#ECB938&ln&#F3C954&lP&#F9D870&lv&#FFE88C&lP&8) ";
    private static final java.util.Set<String> OLD_PREFIXES = java.util.Set.of("&8(&#FFB86BGenPvP&8) ", "&8(&#E09A00G&#E6AA1Ce&#ECB938n&#F3C954P&#F9D870v&#FFE88CP&8) ", "&8(&#E09A00G&#E6AA1CE&#ECB938N&#F3C954P&#F9D870V&#FFE88CP&8) ", "&8&l(&#E09A00&lG&#E6AA1C&le&#ECB938&ln&#F3C954&lP&#F9D870&lv&#FFE88C&lP&8&l)&8 ", "&8(&#E09A00&lG&#E6AA1C&le&#ECB938&ln&#F3C954&lP&#F9D870&lv&#FFE88C&lP&8)&8 ", "&8(&#E09A00&lG&#E6AA1C&le&#ECB938&ln&#F3C954&lP&#F9D870&lv&#FFE88C&lP&8)  ",
            "&8(&#FF8A8ASự kiện&8) ", "&8(&#FFD166Level&8) ");

    private final Cfg cfg;
    private final String prefix;
    private final List<String> noPrefix;

    public Messages(Cfg cfg) {
        this.cfg = cfg;
        String p = cfg.str("prefix", DEFAULT_PREFIX);
        // the own tag of an older jar (GenCore, GenEvents, GenLevel, GenShop) or the lower-case GenPvP, untouched:
        // the GenPvP prefix
        this.prefix = OLD_PREFIXES.contains(p) ? DEFAULT_PREFIX : p;
        this.noPrefix = cfg.list("no-prefix");
    }

    /** The raw text of a key ({@code &} codes, placeholders not filled); a list is joined by new lines. */
    public String raw(String key) {
        return String.join("\n", linesOf(key));
    }

    /** Lines of a key: the server's file, else the jar's messages.yml (keys a newer jar added). */
    private List<String> linesOf(String key) {
        return cfg.list(key);
    }

    public String text(String key, Object... placeholders) {
        return Text.fill(raw(key), placeholders);
    }

    public void send(CommandSender to, String key, Object... placeholders) {
        if (to == null) return;
        List<String> lines = linesOf(key);
        if (lines.isEmpty() || (lines.size() == 1 && lines.get(0).isEmpty())) return;
        boolean prefixed = !noPrefix.contains(key);
        for (String line : lines) {
            String filled = Text.fill(line, placeholders);
            // an empty line spaces the message out (no prefix on it)
            if (filled.isEmpty()) {
                to.sendMessage(net.kyori.adventure.text.Component.empty());
                continue;
            }
            to.sendMessage(Text.color(prefixed ? prefix + filled : filled));
        }
    }

    /** To every online player (and the console). */
    public void broadcast(String key, Object... placeholders) {
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) send(p, key, placeholders);
        send(org.bukkit.Bukkit.getConsoleSender(), key, placeholders);
    }

    public void actionbar(Player to, String key, Object... placeholders) {
        String text = text(key, placeholders);
        if (to != null && !text.isEmpty()) to.sendActionBar(Text.color(text));
    }

    /** Title + subtitle from {@code <key>.title} / {@code <key>.subtitle}. */
    public void title(Player to, String key, Object... placeholders) {
        if (to == null) return;
        String title = text(key + ".title", placeholders);
        String sub = text(key + ".subtitle", placeholders);
        if (title.isEmpty() && sub.isEmpty()) return;
        to.showTitle(Title.title(Text.color(title), Text.color(sub),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(900), Duration.ofMillis(300))));
    }

    public Component component(String key, Object... placeholders) {
        return Text.color(text(key, placeholders));
    }
}
