package com.dex.gencore.clan;

import com.dex.genclans.api.Clan;
import com.dex.genclans.api.ClanRole;
import com.dex.genclans.api.ClanService;
import com.dex.genclans.api.event.ClanDisbandEvent;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** {@link ClanBridge} over the GenClans API. Only created when GenClans is enabled. */
public final class GenClansBridge implements ClanBridge, Listener {

    private final ClanService service;
    private final Consumer<UUID> onDisband;
    private final Consumer<UUID> onJoin;

    private GenClansBridge(ClanService service, Consumer<UUID> onDisband, Consumer<UUID> onJoin) {
        this.service = service;
        this.onDisband = onDisband;
        this.onJoin = onJoin;
    }

    /** {@code null} when GenClans registered no service. */
    public static GenClansBridge create(Plugin plugin, Consumer<UUID> onDisband, Consumer<UUID> onJoin) {
        var rsp = Bukkit.getServicesManager().getRegistration(ClanService.class);
        if (rsp == null) return null;
        GenClansBridge bridge = new GenClansBridge(rsp.getProvider(), onDisband, onJoin);
        Bukkit.getPluginManager().registerEvents(bridge, plugin);
        return bridge;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDisband(ClanDisbandEvent event) {
        onDisband.accept(event.clan().uuid());
    }

    /** Leaving / kicked / disband: what happens to the generators that member placed (GenCorePlugin#memberLeft). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onLeave(com.dex.genclans.api.event.ClanMemberLeaveEvent event) {
        if (onLeave != null) onLeave.accept(event.player(), event.clan().uuid());
    }

    private static java.util.function.BiConsumer<UUID, UUID> onLeave;

    public static void onLeave(java.util.function.BiConsumer<UUID, UUID> handler) {
        onLeave = handler;
    }

    /** Joining a clan starts the wait before a raid shield can be bought. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(com.dex.genclans.api.event.ClanMemberJoinEvent event) {
        onJoin.accept(event.player());
    }

    @Override
    public UUID clanOf(UUID player) {
        return service.clanOf(player).map(Clan::uuid).orElse(null);
    }

    @Override
    public boolean isAlly(UUID clanA, UUID clanB) {
        return service.isAlly(clanA, clanB);
    }

    @Override
    public String name(UUID clan) {
        return service.clan(clan).map(Clan::nameAmpersand).orElse("?");
    }

    @Override
    public Collection<UUID> members(UUID clan) {
        return service.clan(clan).<Collection<UUID>>map(Clan::members).orElse(List.of());
    }

    @Override
    public boolean anyOnline(UUID clan) {
        for (UUID m : members(clan)) if (Bukkit.getPlayer(m) != null) return true;
        return false;
    }

    @Override
    public boolean can(UUID player, String permission) {
        return service.hasPermission(player, permission);
    }

    @Override
    public boolean manages(UUID player) {
        Optional<ClanRole> role = service.roleOf(player);
        return role.isPresent() && (role.get() == ClanRole.LEADER || role.get() == ClanRole.VICE);
    }

    @Override
    public ClanInfo info(UUID clan) {
        return service.clan(clan).map(c -> new ClanInfo(c.nameAmpersand(), c.key(), c.leader(), c.members().size(),
                c.maxMembers(), c.allies(), c.points())).orElse(null);
    }
}
