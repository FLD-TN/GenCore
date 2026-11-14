package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.menu.LibraryTab;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.util.Heads;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Pika inventory pets ({@code pets.yml}): right click the pet item to use its ability, then it cools down. Every use
 * gives the pet XP; a higher level makes the ability stronger ({@code ...-per-level}). The level lives on the item.
 */
public final class Pets implements Listener {

    /** What a pet does. */
    public enum Ability {
        /** x{@code multiplier} generator drops in the own cube the player stands in (Bankrat). */
        DROP_BOOST,
        /** Pushes enemies away (Blasttail). */
        KNOCKBACK,
        /** Sets enemies on fire (Blazehound). */
        IGNITE,
        /** Launches the player up, slow falling down (Cloudling). */
        LAUNCH,
        /** Enemies cannot move or jump (Frostwyrm). */
        FREEZE,
        /** Potion effects on the team around (Ironback Turtle). */
        TEAM_EFFECT,
        /** Potion effects on the player (Phantom Lynx). */
        SELF_EFFECT,
        /** Lightning on enemies: damage + fire (Thunderfox). */
        LIGHTNING,
        /** Potion effects on enemies (Toxifly). */
        ENEMY_EFFECT,
        /** A cage of blocks around the nearest enemy (Trapjaw). */
        JAIL,
        /** Cobwebs on enemies (Trap Spider). */
        WEB
    }

    private final GenCorePlugin plugin;
    private final NamespacedKey levelKey;
    private final NamespacedKey xpKey;
    /** player:pet -> cooldown end (ms). */
    private final Map<String, Long> cooldowns = new HashMap<>();
    /** cube -> [multiplier, until ms] of a Bankrat. */
    private final Map<CubePos, double[]> boosts = new HashMap<>();

    public Pets(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.levelKey = new NamespacedKey(plugin, "pet_level");
        this.xpKey = new NamespacedKey(plugin, "pet_xp");
        LibraryTab.extra("pets", p -> {
            List<ItemStack> out = new ArrayList<>();
            for (String id : ids()) {
                ItemStack it = item(id, 1, 0);
                if (it != null) out.add(it);
            }
            return out;
        });
    }

    private Cfg cfg() {
        return plugin.petsCfg();
    }

    private Cfg pet(String id) {
        return id == null ? null : cfg().section("pets." + id);
    }

    public List<String> ids() {
        return cfg().keys("pets");
    }

    // ------------------------------------------------------------------ levels

    /** XP needed for the next level (levels.xp in pets.yml); max level = entries + 1. */
    private List<Integer> xpTable() {
        List<Integer> out = new ArrayList<>();
        for (String s : cfg().list("levels.xp")) {
            try {
                out.add(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    public int maxLevel() {
        return xpTable().size() + 1;
    }

    private int level(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return 1;
        Integer l = item.getItemMeta().getPersistentDataContainer().get(levelKey, PersistentDataType.INTEGER);
        return l == null ? 1 : Math.max(1, Math.min(maxLevel(), l));
    }

    private int xp(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return 0;
        Integer x = item.getItemMeta().getPersistentDataContainer().get(xpKey, PersistentDataType.INTEGER);
        return x == null ? 0 : x;
    }

    /** base + per-level * (level - 1). */
    private static double value(Cfg pet, String key, double fallback, int level) {
        return pet.num(key, fallback) + pet.num(key + "-per-level", 0) * (level - 1);
    }

    private static String time(int seconds) {
        int m = seconds / 60;
        int s = seconds % 60;
        if (m == 0) return s + "s";
        return s == 0 ? m + "m" : m + "m " + s + "s";
    }

    // ------------------------------------------------------------------ items

    /** The pet item at that level, null when the id is not in pets.yml. */
    public ItemStack item(String id, int level, int xp) {
        Cfg pet = pet(id);
        if (pet == null) return null;
        int max = maxLevel();
        level = Math.max(1, Math.min(max, level));
        List<Integer> table = xpTable();
        int need = level >= max ? 0 : table.get(level - 1);
        Object[] ph = {"level", level, "max", max, "xp", xp, "need", need,
                "cooldown", time((int) value(pet, "cooldown", 60, level)),
                "radius", Numbers.format(value(pet, "radius", 6, level)),
                "seconds", Numbers.format(value(pet, "seconds", 5, level)),
                "multiplier", Numbers.format(value(pet, "multiplier", 1, level)),
                "damage", Numbers.format(value(pet, "damage", 0, level) / 2.0),
                "size", (int) value(pet, "size", 1, level)};
        List<String> lore = new ArrayList<>(Text.fill(cfg().list("item.lore-top"), ph));
        lore.addAll(Text.fill(pet.list("lore"), ph));
        lore.addAll(Text.fill(cfg().list(level >= max ? "item.lore-bottom-max" : "item.lore-bottom"), ph));
        Material m = Material.matchMaterial(pet.str("material", "EGG"));
        ItemStack head = Heads.head(pet.str("texture", ""), m == null ? Material.EGG : m);
        ItemStack item = plugin.items().pet(head.getType(), id,
                Text.fill(cfg().str("item.name", "%name% &7[Lv. %level%]"), "name", pet.str("name", id), "level", level),
                lore);
        Heads.copyTexture(head, item);
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(levelKey, PersistentDataType.INTEGER, level);
        pdc.set(xpKey, PersistentDataType.INTEGER, xp);
        // one pet per slot: every pet keeps its own level
        meta.setMaxStackSize(1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isPet(ItemStack item) {
        return plugin.items().is(item, GenItems.Kind.PET);
    }

    // ------------------------------------------------------------------ use

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        ItemStack item = event.getItem();
        if (!isPet(item)) return;
        // spawn eggs / heads never do their vanilla thing
        event.setCancelled(true);
        Action a = event.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
        use(event.getPlayer(), item);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onEntity(PlayerInteractEntityEvent event) {
        ItemStack item = event.getPlayer().getInventory().getItem(event.getHand());
        if (isPet(item)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (isPet(event.getItem())) event.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        long now = System.currentTimeMillis();
        cooldowns.values().removeIf(until -> until <= now);
        boosts.values().removeIf(b -> b[1] <= now);
    }

    private void use(Player p, ItemStack item) {
        String id = plugin.items().id(item);
        Cfg pet = pet(id);
        if (pet == null) return;
        Ability ability;
        try {
            ability = Ability.valueOf(pet.str("ability", "").toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("[pets.yml] " + id + ": unknown ability " + pet.str("ability", ""));
            return;
        }
        String key = p.getUniqueId() + ":" + id;
        long now = System.currentTimeMillis();
        Long until = cooldowns.get(key);
        if (until != null && until > now) {
            plugin.messages().send(p, "cooldown", "seconds", (until - now + 999) / 1000);
            plugin.sounds().error(p);
            return;
        }
        if (ability != Ability.SELF_EFFECT && ability != Ability.LAUNCH
                && plugin.rules().inSpawn(BlockPos.of(p.getLocation()))) {
            plugin.messages().send(p, "spawn-protected");
            return;
        }
        int level = level(item);
        if (!run(p, pet, ability, level)) return;
        cooldowns.put(key, now + (long) (value(pet, "cooldown", 60, level) * 1000));
        plugin.stats().add(p.getUniqueId(), "pet-used", 1);
        plugin.messages().send(p, "pet-used", "name", pet.str("name", id));
        gainXp(p, item, id, level);
    }

    /** +xp-per-use; a full bar = next level (the item in hand is replaced). */
    private void gainXp(Player p, ItemStack item, String id, int level) {
        int max = maxLevel();
        if (level >= max) return;
        int xp = xp(item) + Math.max(1, cfg().integer("levels.xp-per-use", 1));
        int need = xpTable().get(level - 1);
        if (xp >= need) {
            level++;
            xp = 0;
            plugin.messages().send(p, "pet-level-up", "name", pet(id).str("name", id), "level", level);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.4f);
        }
        ItemStack fresh = item(id, level, xp);
        if (fresh == null) return;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.isSimilar(item) || id.equals(plugin.items().id(hand))) p.getInventory().setItemInMainHand(fresh);
    }

    /** Players around that are not of the team (alive, survival, not in spawn). */
    private List<Player> enemies(Player p, double radius) {
        List<Player> out = new ArrayList<>();
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        double r2 = radius * radius;
        for (Player o : p.getWorld().getPlayers()) {
            if (o.equals(p) || o.isDead() || o.getGameMode() == GameMode.CREATIVE
                    || o.getGameMode() == GameMode.SPECTATOR) continue;
            if (o.getLocation().distanceSquared(p.getLocation()) > r2) continue;
            UUID oc = plugin.clans().clanOf(o.getUniqueId());
            if (clan != null && oc != null && plugin.clans().friendly(clan, oc)) continue;
            if (plugin.rules().inSpawn(BlockPos.of(o.getLocation()))) continue;
            out.add(o);
        }
        return out;
    }

    private List<Player> team(Player p, double radius) {
        List<Player> out = new ArrayList<>();
        out.add(p);
        UUID clan = plugin.clans().clanOf(p.getUniqueId());
        if (clan == null) return out;
        double r2 = radius * radius;
        for (Player o : p.getWorld().getPlayers()) {
            if (o.equals(p) || o.getLocation().distanceSquared(p.getLocation()) > r2) continue;
            UUID oc = plugin.clans().clanOf(o.getUniqueId());
            if (oc != null && plugin.clans().friendly(clan, oc)) out.add(o);
        }
        return out;
    }

    private static PotionEffectType effect(String key) {
        NamespacedKey k = NamespacedKey.fromString(key.toLowerCase(Locale.ROOT));
        return k == null ? null : Registry.EFFECT.get(k);
    }

    /** "name level seconds" lines; seconds grow with seconds-per-level. */
    private void effects(Cfg pet, int level, List<Player> to) {
        double extra = pet.num("seconds-per-level", 0) * (level - 1);
        for (String line : pet.list("effects")) {
            String[] s = line.trim().split("\\s+");
            PotionEffectType type = effect(s[0]);
            if (type == null) continue;
            int amp = s.length > 1 ? Math.max(0, Integer.parseInt(s[1]) - 1) : 0;
            int ticks = (int) (((s.length > 2 ? Double.parseDouble(s[2]) : 5) + extra) * 20);
            for (Player o : to) o.addPotionEffect(new PotionEffect(type, ticks, amp));
        }
    }

    private boolean noTarget(Player p, double radius) {
        plugin.messages().send(p, "pet-no-target", "radius", Numbers.format(radius));
        plugin.sounds().error(p);
        return false;
    }

    /** Runs the ability; false = nothing happened (no cooldown, no XP). */
    private boolean run(Player p, Cfg pet, Ability ability, int level) {
        double radius = value(pet, "radius", 6, level);
        double seconds = value(pet, "seconds", 5, level);
        Location at = p.getLocation();
        switch (ability) {
            case DROP_BOOST -> {
                BlockPos pos = BlockPos.of(at);
                UUID clan = plugin.clans().clanOf(p.getUniqueId());
                if (clan == null || !clan.equals(plugin.cubes().owner(pos))) {
                    plugin.messages().send(p, "pet-own-cube");
                    plugin.sounds().error(p);
                    return false;
                }
                boosts.put(pos.cube(), new double[]{value(pet, "multiplier", 10, level),
                        System.currentTimeMillis() + (long) (seconds * 1000)});
                p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at.clone().add(0, 1, 0), 40, 1.5, 1, 1.5, 0);
                p.getWorld().playSound(at, Sound.ENTITY_PLAYER_LEVELUP, 1f, 2f);
            }
            case KNOCKBACK -> {
                List<Player> list = enemies(p, radius);
                if (list.isEmpty()) return noTarget(p, radius);
                double power = value(pet, "power", 1.6, level);
                for (Player o : list) {
                    Vector v = o.getLocation().toVector().subtract(at.toVector()).setY(0);
                    if (v.lengthSquared() < 0.01) v = new Vector(0, 0, 1);
                    o.setVelocity(v.normalize().multiply(power).setY(0.6));
                }
                p.getWorld().spawnParticle(Particle.EXPLOSION, at, 3, 1, 0.5, 1, 0);
                p.getWorld().playSound(at, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 0.8f);
            }
            case IGNITE -> {
                List<Player> list = enemies(p, radius);
                if (list.isEmpty()) return noTarget(p, radius);
                for (Player o : list) {
                    o.setFireTicks(Math.max(o.getFireTicks(), (int) (seconds * 20)));
                    o.getWorld().spawnParticle(Particle.FLAME, o.getLocation().add(0, 1, 0), 20, 0.3, 0.6, 0.3, 0.02);
                }
                p.getWorld().playSound(at, Sound.ENTITY_BLAZE_SHOOT, 1f, 1f);
            }
            case LAUNCH -> {
                p.setVelocity(p.getVelocity().setY(value(pet, "power", 1.8, level)));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, (int) (seconds * 20), 0));
                p.getWorld().spawnParticle(Particle.CLOUD, at, 30, 0.5, 0.2, 0.5, 0.05);
                p.getWorld().playSound(at, Sound.ENTITY_BREEZE_JUMP, 1f, 1f);
            }
            case FREEZE -> {
                List<Player> list = enemies(p, radius);
                if (list.isEmpty()) return noTarget(p, radius);
                int ticks = (int) (seconds * 20);
                for (Player o : list) {
                    o.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 6));
                    // jump boost 250 (negative) = no jumping
                    o.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, ticks, 250));
                    o.setFreezeTicks(Math.max(o.getFreezeTicks(), o.getMaxFreezeTicks() + ticks));
                    o.getWorld().spawnParticle(Particle.SNOWFLAKE, o.getLocation().add(0, 1, 0), 30, 0.4, 0.8, 0.4, 0.01);
                }
                p.getWorld().playSound(at, Sound.BLOCK_GLASS_BREAK, 1f, 0.6f);
            }
            case TEAM_EFFECT -> {
                List<Player> list = team(p, radius);
                effects(pet, level, list);
                for (Player o : list) {
                    o.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, o.getLocation().add(0, 1, 0), 15, 0.3, 0.6, 0.3, 0.1);
                }
                p.getWorld().playSound(at, Sound.ITEM_ARMOR_EQUIP_NETHERITE, 1f, 0.8f);
            }
            case SELF_EFFECT -> {
                effects(pet, level, List.of(p));
                p.getWorld().spawnParticle(Particle.WITCH, at.clone().add(0, 1, 0), 30, 0.4, 0.8, 0.4, 0);
                p.getWorld().playSound(at, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1f, 1f);
            }
            case LIGHTNING -> {
                List<Player> list = enemies(p, radius);
                if (list.isEmpty()) return noTarget(p, radius);
                double damage = value(pet, "damage", 4, level);
                for (Player o : list) {
                    // the bolt is only a show: damage and fire are given here (no block fires, no chain hits)
                    o.getWorld().strikeLightningEffect(o.getLocation());
                    if (damage > 0) o.damage(damage, p);
                    o.setFireTicks(Math.max(o.getFireTicks(), (int) (seconds * 20)));
                }
            }
            case ENEMY_EFFECT -> {
                List<Player> list = enemies(p, radius);
                if (list.isEmpty()) return noTarget(p, radius);
                effects(pet, level, list);
                for (Player o : list) {
                    o.getWorld().spawnParticle(Particle.ITEM_SLIME, o.getLocation().add(0, 1, 0), 20, 0.3, 0.6, 0.3, 0);
                }
                p.getWorld().playSound(at, Sound.ENTITY_BEE_STING, 1f, 0.8f);
            }
            case JAIL -> {
                List<Player> list = enemies(p, radius);
                if (list.isEmpty()) return noTarget(p, radius);
                Player target = list.get(0);
                for (Player o : list) {
                    if (o.getLocation().distanceSquared(at) < target.getLocation().distanceSquared(at)) target = o;
                }
                Material m = Material.matchMaterial(pet.str("block", "IRON_BARS"));
                int half = Math.max(1, (int) value(pet, "size", 1, level));
                Block c = target.getLocation().getBlock();
                List<Block> blocks = new ArrayList<>();
                for (int dx = -half - 1; dx <= half + 1; dx++) {
                    for (int dz = -half - 1; dz <= half + 1; dz++) {
                        boolean wall = Math.abs(dx) == half + 1 || Math.abs(dz) == half + 1;
                        for (int y = -1; y <= 3; y++) {
                            if (wall || y == -1 || y == 3) blocks.add(c.getRelative(dx, y, dz));
                        }
                    }
                }
                Location centre = c.getLocation().add(0.5, 0, 0.5);
                centre.setYaw(target.getLocation().getYaw());
                centre.setPitch(target.getLocation().getPitch());
                target.teleport(centre);
                plugin.combatItems().placeTemporary(p, blocks, m == null ? Material.IRON_BARS : m, (int) seconds);
                target.getWorld().playSound(centre, Sound.BLOCK_IRON_DOOR_CLOSE, 1f, 0.6f);
            }
            case WEB -> {
                List<Player> list = enemies(p, radius);
                if (list.isEmpty()) return noTarget(p, radius);
                List<Block> blocks = new ArrayList<>();
                for (Player o : list) {
                    Block feet = o.getLocation().getBlock();
                    blocks.add(feet);
                    blocks.add(feet.getRelative(0, 1, 0));
                }
                plugin.combatItems().placeTemporary(p, blocks, Material.COBWEB, (int) seconds);
                p.getWorld().playSound(at, Sound.ENTITY_SPIDER_AMBIENT, 1f, 0.8f);
            }
        }
        return true;
    }

    /** Bankrat: drops multiplier of every cube that has one (computed once per drop round). */
    public Map<CubePos, Double> dropBoosts() {
        if (boosts.isEmpty()) return Map.of();
        long now = System.currentTimeMillis();
        boosts.values().removeIf(b -> b[1] <= now);
        Map<CubePos, Double> out = new HashMap<>();
        for (Map.Entry<CubePos, double[]> e : boosts.entrySet()) out.put(e.getKey(), e.getValue()[0]);
        return out;
    }
}
