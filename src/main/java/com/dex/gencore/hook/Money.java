package com.dex.gencore.hook;

import org.bukkit.OfflinePlayer;

/** The server's money (Vault), behind an interface so tests can use a fake bank. */
public interface Money {

    double balance(OfflinePlayer p);

    /** Takes {@code amount}; false and nothing taken when the player has less. */
    boolean take(OfflinePlayer p, double amount);

    void give(OfflinePlayer p, double amount);

    /** No economy plugin: nothing can be bought or sold. */
    Money NONE = new Money() {
        @Override
        public double balance(OfflinePlayer p) {
            return 0;
        }

        @Override
        public boolean take(OfflinePlayer p, double amount) {
            return amount <= 0;
        }

        @Override
        public void give(OfflinePlayer p, double amount) {
        }
    };
}
