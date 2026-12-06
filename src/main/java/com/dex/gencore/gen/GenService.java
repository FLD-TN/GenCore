package com.dex.gencore.gen;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Settings;
import com.dex.gencore.config.Types;
import com.dex.gencore.item.GenItems;
import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;
import com.dex.gencore.util.Numbers;
import com.dex.gencore.util.Text;
import com.dex.gencore.world.Generators;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

/** Generators at work: drops into piles, pile entities, selling, upgrades and repairs. Main thread. */
public final class GenService {

    private final GenCorePlugin plugin;
    private final NamespacedKey pileKey;
    /** Multiplies what a player gets for drops (money totems, outposts: later phases). */
    private final List<ToDoubleFunction<Player>> boosts = new ArrayList<>();

    public GenService(GenCorePlugin plugin) {
        this.plugin = plugin;
        this.pileKey = new NamespacedKey(plugin, "pile");
    }

    private final java.util.List<java.util.function.Supplier<Map<CubePos, Double>>> dropBoosts =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Drops multiplier per cube of another plugin (Bankrat pet), asked once per round. */
    public void addDropBoost(java.util.function.Supplier<Map<CubePos, Double>> boost) {
        dropBoosts.add(boost);
    }

    public void addBoost(ToDoubleFunction<Player> boost) {
        boosts.add(boost);
    }

    /** Extra drops multiplier of a clan's generators, added (GenEvents Goldrush: 0.15), asked once per round. */
    private final List<java.util.function.ToDoubleFunction<UUID>> clanBonuses = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void addClanDropBonus(java.util.function.ToDoubleFunction<UUID> bonus) {
        clanBonuses.add(bonus);
    }

    /** Parts of a drop not given yet (x1.15 of 4 = 4.6: 4 now, 0.6 carried to the next round). */
    private final Map<Piles.Key, Double> carry = new HashMap<>();

    /** Base money per second of the working generators a player placed (no boosts). Menu + %gencore_income%. */
    public double income(UUID owner) {
        double sum = 0;
        for (Generators.Placed g : plugin.gens().ownedBy(owner)) {
            Types.Generator t = plugin.types().generator(g.type());
            if (t != null && plugin.rules().active(g.pos(), g.clan())) sum += t.income();
        }
        return sum;
    }

    public double multiplier(Player p) {
        double m = 1;
        for (ToDoubleFunction<Player> b : boosts) m *= Math.max(0, b.applyAsDouble(p));
        return m;
    }

    private Settings s() {
        return plugin.settings();
    }

    // ------------------------------------------------------------------ production

    /** Every {@code drops.interval-seconds}: each working generator adds {@code drops.amount} to its pile. */
    public void produce() {
        Settings s = s();
        Map<UUID, Boolean> online = new HashMap<>();
        Map<Piles.Key, Boolean> changed = new HashMap<>();
        // Money Totems of every cube, once per round (not once per generator)
        Map<CubePos, Double> totems = plugin.placedTotems() == null ? Map.of() : plugin.placedTotems().multipliers();
        // other plugins (Bankrat pet): the biggest multiplier of a cube counts
        Map<CubePos, Double> extra = new HashMap<>();
        for (var b : dropBoosts) {
            try {
                b.get().forEach((cube, m) -> extra.merge(cube, m, Math::max));
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("drop boost failed: " + ex);
            }
        }
        boolean loadedOnly = plugin.cfg().bool("drops.only-loaded-chunks", false);
        String stack = plugin.cfg().str("drops.boost-stack", "add").toLowerCase(java.util.Locale.ROOT);
        Map<UUID, Double> clanBonus = new HashMap<>();
        for (Generators.Placed g : plugin.gens().all()) {
            // owner 28/11/2026: a cube without its core (broken) stops its generators (why they must sit in a
            // claimed cube); they can be stolen, and the pile left there is anyone's to pick up and sell
            if (!plugin.rules().active(g.pos(), g.clan())) continue;
            // the pile is only a number: it fills while the chunk is unloaded too (the clan may be at an event)
            if (loadedOnly && !g.pos().chunkLoaded()) continue;
            if (s.dropOnlyWhenOnline()
                    && !online.computeIfAbsent(g.clan(), c -> plugin.clans().anyOnline(c))) continue;
            Piles.Key key = new Piles.Key(g.cube(), g.type());
            // Money Totem in this cube: x3 drops (Pika)
            double totem = totems.getOrDefault(g.cube(), 1.0);
            double pet = extra.getOrDefault(g.cube(), 1.0);
            // Money Totem + Bankrat in one cube: add (x3 + x5 = x8, owner 26/11/2026), multiply (x15) or the bigger
            double mult = switch (stack) {
                case "multiply" -> totem * pet;
                case "max" -> Math.max(totem, pet);
                default -> totem > 1 && pet > 1 ? totem + pet : Math.max(totem, pet);
            };
            // clan bonuses (Goldrush +0.15) are added on top
            mult += clanBonus.computeIfAbsent(g.clan(), c -> {
                double b = 0;
                for (var f : clanBonuses) {
                    try {
                        b += Math.max(0, f.applyAsDouble(c));
                    } catch (RuntimeException ex) {
                        plugin.getLogger().warning("clan drop bonus failed: " + ex);
                    }
                }
                return b;
            });
            double exact = s.dropAmount() * mult + carry.getOrDefault(key, 0.0);
            int amount = (int) Math.floor(exact);
            carry.put(key, exact - amount);
            if (amount > 0 && plugin.piles().add(key, amount, s.pileCap()) > 0) changed.put(key, true);
        }
        for (Piles.Key k : changed.keySet()) {
            Piles.Pile pile = plugin.piles().get(k);
            feedHopper(pile);
            show(pile);
        }
    }

    /**
     * A hopper placed right on top of the pile's generator takes the drops (then chests can be chained below it as
     * usual). The pile floats above the hopper while it is full.
     */
    private void feedHopper(Piles.Pile p) {
        if (p == null || p.count() <= 0) return;
        Generators.Placed anchor = plugin.gens().anchor(p.key().cube(), p.key().type());
        if (anchor == null || !anchor.pos().chunkLoaded()) return;
        // any hopper on the generator takes the drops (vanilla behaviour, owner 19/11/2026)
        var above = anchor.pos().offset(0, 1, 0).block();
        if (above == null || above.getType() != org.bukkit.Material.HOPPER) return;
        if (!(above.getState(false) instanceof org.bukkit.block.Hopper hopper)) return;
        org.bukkit.inventory.Inventory inv = hopper.getInventory();
        Types.Generator type = plugin.types().generator(p.key().type());
        if (type == null) return;
        ItemStack like = plugin.items().drop(type, 1);
        int room = 0;
        for (ItemStack s : inv.getStorageContents()) {
            if (s == null || s.getType().isAir()) room += like.getMaxStackSize();
            else if (s.isSimilar(like)) room += Math.max(0, s.getMaxStackSize() - s.getAmount());
        }
        int n = (int) Math.min(room, p.count());
        if (n <= 0) return;
        plugin.piles().take(p, n);
        while (n > 0) {
            int part = Math.min(64, n);
            inv.addItem(plugin.items().drop(type, part));
            n -= part;
        }
        if (p.count() <= 0) {
            removePile(p.entity() == null ? null : Bukkit.getEntity(p.entity()));
        }
    }

    /** Every few seconds: piles in loaded chunks get their entity back (chunk reloads, restarts). */
    public void syncEntities() {
        for (Piles.Pile p : List.copyOf(plugin.piles().all())) {
            Generators.Placed anchor = plugin.gens().anchor(p.key().cube(), p.key().type());
            if (anchor != null && anchor.pos().chunkLoaded()) feedHopper(p);
            show(p);
        }
    }

    /** Spawns or updates the floating item of a pile. */
    public void show(Piles.Pile p) {
        if (p == null || p.count() <= 0) return;
        Types.Generator type = plugin.types().generator(p.key().type());
        if (type == null) return;
        Location at = pileLocation(p);
        if (at == null || !at.isChunkLoaded()) return;
        Entity existing = p.entity() == null ? null : Bukkit.getEntity(p.entity());
        Item item = existing instanceof Item i && i.isValid() ? i : null;
        if (item == null) {
            ItemStack stack = plugin.items().drop(type, (int) Math.min(64, p.count()));
            item = at.getWorld().dropItem(at, stack, i -> {
                i.setPersistent(false);
                i.setUnlimitedLifetime(true);
                i.setCanMobPickup(false);
                // a plain dropped item on top of the generator: it falls like any item (owner 19/11/2026)
                i.setPickupDelay(10);
                // no random hop of a new item entity: it lands right on the generator (owner 27/11/2026); a block on
                // the generator pushes it out to a side (then a hopper can take it)
                i.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
                i.getPersistentDataContainer().set(pileKey, PersistentDataType.STRING, "1");
            });
            plugin.piles().entity(p, item.getUniqueId());
        }
        // owner 01/12/2026: invulnerable = item cleaners (LagFixer WorldCleaner) leave the pile alone (else its
        // floating name stayed in the air); also old piles of an earlier jar
        if (!item.isInvulnerable()) item.setInvulnerable(true);
        // never moved to another generator: it stays (and falls) where it is
        p.lastLocation = item.getLocation();
        ItemStack shown = item.getItemStack();
        int amount = (int) Math.min(64, p.count());
        if (shown.getAmount() != amount) {
            shown.setAmount(amount);
            item.setItemStack(shown);
        }
        // the name floats on a text display riding the item (owner 26/11/2026: the vanilla item name sits right on
        // the item and cannot be raised); built again only when the count changed (or the entity is new)
        TextDisplay label = nameOf(item);
        if (label == null) {
            Item rider = item;
            label = item.getWorld().spawn(item.getLocation(), TextDisplay.class, d -> {
                d.setPersistent(false);
                d.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
                d.setShadowed(true);
                d.getPersistentDataContainer().set(pileNameKey, PersistentDataType.STRING, "1");
                float h = (float) plugin.cfg().num("drops.pile-name-height", 0.4);
                d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(0, h, 0),
                        new org.joml.Quaternionf(), new org.joml.Vector3f(1, 1, 1), new org.joml.Quaternionf()));
            });
            rider.addPassenger(label);
            item.setCustomNameVisible(false);
            p.namedFor = null;
        }
        if (!item.getUniqueId().equals(p.namedFor) || p.namedCount != p.count()) {
            label.text(Text.color(Text.fill(s().pileName(), "name", type.dropName(),
                    "amount", Numbers.grouped(p.count()))));
            p.namedFor = item.getUniqueId();
            p.namedCount = p.count();
        }
    }

    private final org.bukkit.NamespacedKey pileNameKey = new org.bukkit.NamespacedKey("gencore", "pile-name");

    /** The floating name riding a pile item, {@code null} when it has none yet. */
    private TextDisplay nameOf(Item item) {
        for (Entity e : item.getPassengers()) {
            if (e instanceof TextDisplay d && d.getPersistentDataContainer().has(pileNameKey, PersistentDataType.STRING)) {
                return d;
            }
        }
        return null;
    }

    /** Removes a pile item and the name riding it. */
    private void removePile(Entity e) {
        if (e == null) return;
        for (Entity rider : List.copyOf(e.getPassengers())) {
            if (rider instanceof TextDisplay) rider.remove();
        }
        e.remove();
    }

    /** Where it last was (it stays put), else above the oldest generator of the pile's type in its cube. */
    private Location pileLocation(Piles.Pile p) {
        if (p.lastLocation != null) return p.lastLocation;
        Generators.Placed anchor = plugin.gens().anchor(p.key().cube(), p.key().type());
        if (anchor != null) {
            Location c = anchor.pos().center();
            if (c == null) return null;
            var above = anchor.pos().offset(0, 1, 0).block();
            boolean hopper = above != null && above.getType() == org.bukkit.Material.HOPPER;
            return c.add(0, hopper ? 1.85 : 0.85, 0);
        }
        if (p.lastLocation != null) return p.lastLocation;
        CubePos cube = p.key().cube();
        World w = Bukkit.getWorld(cube.world());
        return w == null ? null : new Location(w, cube.minX() + 8.5, cube.minY() + 8.5, cube.minZ() + 8.5);
    }

    public boolean isPileEntity(Entity e) {
        return e.getPersistentDataContainer().has(pileKey, PersistentDataType.STRING);
    }

    public Piles.Pile pileOf(Entity e) {
        return plugin.piles().byEntity(e.getUniqueId());
    }

    /** A player stands on a pile: gives full stacks while there is room; returns how many were given. */
    public long pickUp(Player p, Piles.Pile pile) {
        Types.Generator type = plugin.types().generator(pile.key().type());
        if (type == null) return 0;
        long given = 0;
        PlayerInventory inv = p.getInventory();
        while (pile.count() > 0) {
            int want = (int) Math.min(64, pile.count());
            ItemStack stack = plugin.items().drop(type, want);
            Map<Integer, ItemStack> left = inv.addItem(stack);
            int notFit = left.values().stream().mapToInt(ItemStack::getAmount).sum();
            int took = want - notFit;
            if (took > 0) {
                plugin.piles().take(pile, took);
                given += took;
            }
            if (notFit > 0) break;
        }
        afterTake(pile);
        return given;
    }

    /** A hopper pulls one stack. Returns the stack to put in it, or {@code null}. */
    public ItemStack hopperTake(Piles.Pile pile, int room) {
        Types.Generator type = plugin.types().generator(pile.key().type());
        if (type == null || room <= 0) return null;
        int n = (int) Math.min(Math.min(64, room), pile.count());
        if (n <= 0) return null;
        plugin.piles().take(pile, n);
        afterTake(pile);
        return plugin.items().drop(type, n);
    }

    private void afterTake(Piles.Pile pile) {
        if (pile.count() <= 0) {
            removePile(pile.entity() == null ? null : Bukkit.getEntity(pile.entity()));
        } else {
            show(pile);
        }
    }

    // ------------------------------------------------------------------ selling

    public record Sale(int items, double money) {
    }

    /** Sells drops: the stack in hand, or every drop in the inventory. */
    public Sale sell(Player p, boolean all) {
        PlayerInventory inv = p.getInventory();
        int count = 0;
        double money = 0;
        double mult = multiplier(p);
        if (all) {
            ItemStack[] contents = inv.getStorageContents();
            for (int i = 0; i < contents.length; i++) {
                double value = value(contents[i]);
                if (value < 0) continue;
                count += contents[i].getAmount();
                money += value * contents[i].getAmount() * mult;
                contents[i] = null;
            }
            inv.setStorageContents(contents);
            ItemStack off = inv.getItemInOffHand();
            double v = value(off);
            if (v >= 0) {
                count += off.getAmount();
                money += v * off.getAmount() * mult;
                inv.setItemInOffHand(null);
            }
        } else {
            ItemStack hand = inv.getItemInMainHand();
            double value = value(hand);
            if (value < 0) return new Sale(0, 0);
            count = hand.getAmount();
            money = value * count * mult;
            inv.setItemInMainHand(null);
        }
        if (count > 0) {
            plugin.money().give(p, money);
            plugin.stats().add(p.getUniqueId(), com.dex.gencore.profile.Stats.MONEY_EARNED, money);
            plugin.stats().add(p.getUniqueId(), com.dex.gencore.profile.Stats.DROPS_SOLD, count);
        }
        return new Sale(count, money);
    }

    /** Auto-sell: a whole pile picked up is sold instead of going into the inventory. */
    public Sale sellPile(Player p, Piles.Pile pile) {
        Types.Generator type = plugin.types().generator(pile.key().type());
        if (type == null || pile.count() <= 0) return new Sale(0, 0);
        int n = (int) Math.min(Integer.MAX_VALUE, pile.count());
        double money = plugin.items().dropValue(type) * n * multiplier(p);
        plugin.piles().take(pile, n);
        afterTake(pile);
        return paid(p, n, money);
    }

    private Sale paid(Player p, int count, double money) {
        if (count > 0) {
            plugin.money().give(p, money);
            plugin.stats().add(p.getUniqueId(), com.dex.gencore.profile.Stats.MONEY_EARNED, money);
            plugin.stats().add(p.getUniqueId(), com.dex.gencore.profile.Stats.DROPS_SOLD, count);
        }
        return new Sale(count, money);
    }

    /** Value of one drop item, {@code -1} when the item is not a drop. */
    public double value(ItemStack item) {
        if (!plugin.items().is(item, GenItems.Kind.DROP)) return -1;
        String id = plugin.items().id(item);
        Types.Generator g = plugin.types().generator(id);
        if (g != null) return plugin.items().dropValue(g);
        // generators.yml special-drops (Treasure Gem)
        Types.SpecialDrop d = plugin.types().specialDrop(id);
        return d == null ? -1 : d.value(plugin.week().week());
    }

    // ------------------------------------------------------------------ upgrade / repair

    /** Shop price of a generator this week (discount of its shop category). */
    public double price(Types.Generator g) {
        return com.dex.gencore.api.GenMenuApi.generatorPrice(g);
    }

    /** Cost to go from {@code from} to {@code to}: the difference of this week's prices, never negative. */
    public double upgradeCost(Types.Generator from, Types.Generator to) {
        return Math.max(0, price(to) - price(from));
    }

    public double repairCost(Types.Generator g, int points) {
        return g.price() * s().repairPercent() * Math.max(0, points);
    }

    /** The highest tier reachable now (money, unlocked week). */
    public Types.Generator maxReachable(Player p, Types.Generator from) {
        double balance = plugin.money().balance(p);
        int week = plugin.week().week();
        Types.Generator best = null;
        Types.Generator next = plugin.types().next(from);
        while (next != null && next.unlockWeek() <= week && upgradeCost(from, next) <= balance) {
            best = next;
            next = plugin.types().next(next);
        }
        return best;
    }

    public enum UpgradeResult { OK, MAX_TIER, LOCKED, NO_MONEY }

    /** Upgrades a placed generator to {@code to} (one or more tiers higher). */
    public UpgradeResult upgrade(Player p, Generators.Placed g, Types.Generator to) {
        // gone meanwhile (picked up, stolen): nothing paid, nothing written
        if (plugin.gens().at(g.pos()) != g) return UpgradeResult.MAX_TIER;
        Types.Generator from = plugin.types().generator(g.type());
        if (from == null || to == null || to.tier() <= from.tier()) return UpgradeResult.MAX_TIER;
        if (to.unlockWeek() > plugin.week().week()) return UpgradeResult.LOCKED;
        double cost = upgradeCost(from, to);
        if (!plugin.money().take(p, cost)) return UpgradeResult.NO_MONEY;
        int durability = Math.min(g.durability(), to.durability());
        // a pile of the old type keeps its drops; the generator now feeds the new type's pile
        plugin.gens().change(g, to.id(), Math.max(1, durability));
        BlockPos pos = g.pos();
        var block = pos.block();
        if (block != null) block.setType(to.block(), false);
        return UpgradeResult.OK;
    }
}
