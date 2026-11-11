package com.dex.gencore.hook;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

/** Vault money. GenCore depends on Vault; an economy plugin (EssentialsX...) must also be installed. */
public final class VaultMoney implements Money {

    private final Economy economy;

    private VaultMoney(Economy economy) {
        this.economy = economy;
    }

    /** {@code null} when no economy plugin is registered. */
    public static VaultMoney create() {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        return rsp == null || rsp.getProvider() == null ? null : new VaultMoney(rsp.getProvider());
    }

    @Override
    public double balance(OfflinePlayer p) {
        return economy.getBalance(p);
    }

    @Override
    public boolean take(OfflinePlayer p, double amount) {
        if (amount <= 0) return true;
        if (!economy.has(p, amount)) return false;
        return economy.withdrawPlayer(p, amount).transactionSuccess();
    }

    @Override
    public void give(OfflinePlayer p, double amount) {
        if (amount > 0) economy.depositPlayer(p, amount);
    }
}
