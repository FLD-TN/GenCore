package com.dex.gencore.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A YAML file of the plugin folder over the copy bundled in the jar. Every read takes the server's value first, then
 * the bundled one, then the fallback in code: a jar update never needs the server's files to change.
 */
public final class Cfg {

    private final ConfigurationSection file;
    private final ConfigurationSection bundled;

    public Cfg(ConfigurationSection file, ConfigurationSection bundled) {
        this.file = file;
        this.bundled = bundled;
    }

    /** Copies the bundled file when missing, then reads both. A broken server file falls back to the bundled one. */
    public static Cfg load(JavaPlugin plugin, String name) {
        File f = new File(plugin.getDataFolder(), name);
        if (!f.exists() && plugin.getResource(name) != null) plugin.saveResource(name, false);
        Cfg c = load(f, plugin.getResource(name), plugin.getLogger());
        c.dropOldDefaults(OldDefaults.of(name));
        return c;
    }

    /**
     * Server lines still holding a default that changed in the jar ({@link OldDefaults}) are ignored (in memory only):
     * the jar's new default applies; values changed by hand stay.
     */
    void dropOldDefaults(java.util.Map<String, Object> old) {
        if (file == null || old.isEmpty()) return;
        for (java.util.Map.Entry<String, Object> e : old.entrySet()) {
            if (!file.contains(e.getKey(), true)) continue;
            Object now = file.get(e.getKey());
            Object was = e.getValue();
            boolean same;
            if (now instanceof ConfigurationSection s && was instanceof java.util.Map<?, ?> m) {
                same = s.getValues(false).equals(m);
            } else if (now instanceof List<?> l && was instanceof List<?> w) {
                same = l.stream().map(String::valueOf).toList().equals(w.stream().map(String::valueOf).toList());
            } else {
                same = String.valueOf(now).equals(String.valueOf(was));
            }
            if (same) file.set(e.getKey(), null);
        }
    }

    public static Cfg load(File f, InputStream bundledStream, Logger logger) {
        YamlConfiguration bundled = new YamlConfiguration();
        if (bundledStream != null) {
            try (InputStreamReader r = new InputStreamReader(bundledStream, StandardCharsets.UTF_8)) {
                bundled.load(r);
            } catch (IOException | InvalidConfigurationException ex) {
                logger.log(Level.SEVERE, "Bundled " + f.getName() + " is broken", ex);
            }
        }
        YamlConfiguration yaml = new YamlConfiguration();
        if (f != null && f.exists()) {
            try {
                yaml.load(f);
            } catch (IOException | InvalidConfigurationException ex) {
                logger.severe("[" + f.getName() + "] cannot be read, the bundled defaults are used until it is fixed: "
                        + ex.getMessage());
                yaml = new YamlConfiguration();
            }
        }
        return new Cfg(yaml, bundled);
    }

    /** A YAML text (tests). */
    public static Cfg of(String yaml) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(yaml);
        } catch (InvalidConfigurationException ex) {
            throw new IllegalArgumentException(ex);
        }
        return new Cfg(y, new YamlConfiguration());
    }

    private Object raw(String path) {
        if (file != null && file.contains(path, true)) return file.get(path);
        if (bundled != null && bundled.contains(path, true)) return bundled.get(path);
        return null;
    }

    public boolean has(String path) {
        return raw(path) != null;
    }

    public String str(String path, String fallback) {
        Object v = raw(path);
        return v == null ? fallback : String.valueOf(v);
    }

    public double num(String path, double fallback) {
        Object v = raw(path);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                // fallback
            }
        }
        return fallback;
    }

    public int integer(String path, int fallback) {
        return (int) num(path, fallback);
    }

    public long longValue(String path, long fallback) {
        return (long) num(path, fallback);
    }

    public boolean bool(String path, boolean fallback) {
        Object v = raw(path);
        if (v instanceof Boolean b) return b;
        if (v instanceof String s) return Boolean.parseBoolean(s.trim());
        return fallback;
    }

    public List<String> list(String path) {
        Object v = raw(path);
        List<String> out = new ArrayList<>();
        if (v instanceof List<?> l) {
            for (Object o : l) out.add(String.valueOf(o));
        } else if (v != null) {
            out.add(String.valueOf(v));
        }
        return out;
    }

    /** A sub-section from the server's file if present there, else from the bundled file. */
    public Cfg section(String path) {
        ConfigurationSection f = file == null ? null : file.getConfigurationSection(path);
        boolean inFile = file != null && file.contains(path, true);
        ConfigurationSection b = bundled == null ? null : bundled.getConfigurationSection(path);
        if (!inFile && b == null) return null;
        // missing fields of an entry still come from the bundled copy
        return new Cfg(inFile ? f : null, b);
    }

    /** Server value only (no bundled fallback): a list-like entry the server deleted stays deleted. */
    public boolean fileHas(String path) {
        return file != null && file.contains(path, true);
    }

    /**
     * Keys of a section. A list-like section (generators, shop entries) is taken whole from the server's file when
     * it exists there, so deleting an entry on the server really removes it.
     */
    public List<String> keys(String path) {
        Set<String> out = new LinkedHashSet<>();
        if (file != null && file.isConfigurationSection(path)) {
            out.addAll(file.getConfigurationSection(path).getKeys(false));
            return new ArrayList<>(out);
        }
        if (bundled != null && bundled.isConfigurationSection(path)) {
            out.addAll(bundled.getConfigurationSection(path).getKeys(false));
        }
        return new ArrayList<>(out);
    }

    /** Keys at this level. */
    public List<String> keys() {
        Set<String> out = new LinkedHashSet<>();
        if (file != null) out.addAll(file.getKeys(false));
        if (out.isEmpty() && bundled != null) out.addAll(bundled.getKeys(false));
        return new ArrayList<>(out);
    }
}
