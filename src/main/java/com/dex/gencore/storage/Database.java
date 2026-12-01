package com.dex.gencore.storage;

import com.dex.gencore.util.BlockPos;
import com.dex.gencore.util.CubePos;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite storage, {@code plugins/GenCore/gencore.db}. Everything is loaded once at start-up; changes are written
 * in order on one background thread, so the main thread never waits for the disk.
 */
public final class Database {

    public static final String FILE = "gencore.db";

    public record CubeRow(CubePos cube, UUID clan, BlockPos core, long claimedAt) {
    }

    public record GenRow(BlockPos pos, String type, int durability, UUID owner, UUID clan, long placedAt) {
    }

    public record ProtectionRow(BlockPos pos, String type, int hits, UUID clan) {
    }

    public record BeaconRow(String kind, UUID owner, BlockPos pos) {
    }

    public record PileRow(CubePos cube, String type, long count) {
    }

    @FunctionalInterface
    public interface Sql {
        void run(Connection c) throws SQLException;
    }

    private final ExecutorService executor;
    private final Connection connection;
    private final Logger logger;

    private Database(ExecutorService executor, Connection connection, Logger logger) {
        this.executor = executor;
        this.connection = connection;
        this.logger = logger;
    }

    /** {@code null} when the file cannot be opened. */
    public static Database open(File file, Logger logger) {
        java.util.concurrent.ThreadPoolExecutor ex = new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L,
                TimeUnit.MILLISECONDS, new java.util.concurrent.LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "GenCore-DB");
            t.setDaemon(true);
            return t;
        });
        try {
            Connection c = ex.submit(() -> connect(file)).get(30, TimeUnit.SECONDS);
            return new Database(ex, c, logger);
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Could not open " + file, e);
            ex.shutdownNow();
            return null;
        }
    }

    private static Connection connect(File file) throws Exception {
        file.getParentFile().mkdirs();
        Class.forName("org.sqlite.JDBC");
        Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement st = c.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA synchronous=NORMAL");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS cubes (
                        world TEXT NOT NULL, cx INTEGER NOT NULL, cy INTEGER NOT NULL, cz INTEGER NOT NULL,
                        clan TEXT NOT NULL, core_x INTEGER NOT NULL, core_y INTEGER NOT NULL, core_z INTEGER NOT NULL,
                        claimed_at INTEGER NOT NULL,
                        PRIMARY KEY (world, cx, cy, cz))""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS generators (
                        world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
                        type TEXT NOT NULL, durability INTEGER NOT NULL, owner TEXT NOT NULL, clan TEXT NOT NULL,
                        placed_at INTEGER NOT NULL,
                        PRIMARY KEY (world, x, y, z))""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS protection_blocks (
                        world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
                        type TEXT NOT NULL, hits INTEGER NOT NULL, clan TEXT NOT NULL,
                        PRIMARY KEY (world, x, y, z))""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS beacons (
                        kind TEXT NOT NULL, owner TEXT NOT NULL,
                        world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
                        PRIMARY KEY (kind, owner))""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS piles (
                        world TEXT NOT NULL, cx INTEGER NOT NULL, cy INTEGER NOT NULL, cz INTEGER NOT NULL,
                        type TEXT NOT NULL, count INTEGER NOT NULL,
                        PRIMARY KEY (world, cx, cy, cz, type))""");
            st.execute("CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT NOT NULL)");
            // 0.2.0
            st.execute("""
                    CREATE TABLE IF NOT EXISTS gen_storage (
                        owner TEXT NOT NULL, type TEXT NOT NULL, durability INTEGER NOT NULL, count INTEGER NOT NULL,
                        PRIMARY KEY (owner, type, durability))""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS player_data (
                        uuid TEXT NOT NULL, k TEXT NOT NULL, v TEXT NOT NULL,
                        PRIMARY KEY (uuid, k))""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS shields (
                        clan TEXT PRIMARY KEY, active_until INTEGER NOT NULL, cooldown_until INTEGER NOT NULL)""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS turrets (
                        world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
                        type TEXT NOT NULL, health INTEGER NOT NULL, clan TEXT NOT NULL, owner TEXT NOT NULL,
                        PRIMARY KEY (world, x, y, z))""");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS landmines (
                        world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
                        type TEXT NOT NULL, clan TEXT NOT NULL, owner TEXT NOT NULL,
                        PRIMARY KEY (world, x, y, z))""");
            // 0.3.0: lifetime data (never wiped by a reset): stats, cosmetics..., mail, player vaults
            st.execute("CREATE TABLE IF NOT EXISTS stats (uuid TEXT NOT NULL, k TEXT NOT NULL, v REAL NOT NULL, "
                    + "PRIMARY KEY (uuid, k))");
            st.execute("CREATE TABLE IF NOT EXISTS profile (uuid TEXT NOT NULL, k TEXT NOT NULL, v TEXT NOT NULL, "
                    + "PRIMARY KEY (uuid, k))");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS mail (
                        id INTEGER PRIMARY KEY, receiver TEXT NOT NULL, sender TEXT, sender_name TEXT NOT NULL,
                        sent_at INTEGER NOT NULL, items BLOB NOT NULL)""");
            st.execute("CREATE TABLE IF NOT EXISTS player_vaults (uuid TEXT NOT NULL, n INTEGER NOT NULL, "
                    + "data BLOB NOT NULL, PRIMARY KEY (uuid, n))");
            // 0.3.x: generators with the Offline Generator Upgrade
            st.execute("CREATE TABLE IF NOT EXISTS gen_offline (world TEXT NOT NULL, x INTEGER NOT NULL, "
                    + "y INTEGER NOT NULL, z INTEGER NOT NULL, PRIMARY KEY (world, x, y, z))");
        }
        return c;
    }

    /** Writes waiting; a long queue (slow disk) is logged once a minute. Nothing is dropped. */
    public void warnBacklog() {
        if (executor instanceof java.util.concurrent.ThreadPoolExecutor tp) {
            int n = tp.getQueue().size();
            if (n > 5000) logger.warning("Database: " + n + " write(s) waiting (slow disk?)");
        }
    }

    /** Queues a write; errors are logged with {@code what}. */
    public void write(String what, Sql op) {
        try {
            executor.execute(() -> {
                try {
                    op.run(connection);
                } catch (SQLException ex) {
                    logger.log(Level.SEVERE, "Database write failed: " + what, ex);
                }
            });
        } catch (RejectedExecutionException ex) {
            logger.severe("Database closed, write lost: " + what);
        }
    }

    private <T> T read(java.util.concurrent.Callable<T> task) throws SQLException {
        try {
            return executor.submit(task).get(60, TimeUnit.SECONDS);
        } catch (Exception ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            if (cause instanceof SQLException sql) throw sql;
            throw new SQLException(cause);
        }
    }

    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) logger.severe("Database writes did not finish in 30s");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        try {
            connection.close();
        } catch (SQLException ignored) {
            // closing anyway
        }
    }

    // ------------------------------------------------------------------ loads

    public List<CubeRow> loadCubes() throws SQLException {
        return read(() -> {
            List<CubeRow> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT world, cx, cy, cz, clan, core_x, core_y, core_z, claimed_at FROM cubes")) {
                while (rs.next()) {
                    String w = rs.getString(1);
                    out.add(new CubeRow(new CubePos(w, rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                            UUID.fromString(rs.getString(5)), new BlockPos(w, rs.getInt(6), rs.getInt(7), rs.getInt(8)),
                            rs.getLong(9)));
                }
            }
            return out;
        });
    }

    public List<GenRow> loadGenerators() throws SQLException {
        return read(() -> {
            List<GenRow> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT world, x, y, z, type, durability, owner, clan, placed_at FROM generators")) {
                while (rs.next()) {
                    out.add(new GenRow(new BlockPos(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                            rs.getString(5), rs.getInt(6), UUID.fromString(rs.getString(7)),
                            UUID.fromString(rs.getString(8)), rs.getLong(9)));
                }
            }
            return out;
        });
    }

    public List<ProtectionRow> loadProtection() throws SQLException {
        return read(() -> {
            List<ProtectionRow> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT world, x, y, z, type, hits, clan FROM protection_blocks")) {
                while (rs.next()) {
                    out.add(new ProtectionRow(new BlockPos(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                            rs.getString(5), rs.getInt(6), UUID.fromString(rs.getString(7))));
                }
            }
            return out;
        });
    }

    public List<BeaconRow> loadBeacons() throws SQLException {
        return read(() -> {
            List<BeaconRow> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT kind, owner, world, x, y, z FROM beacons")) {
                while (rs.next()) {
                    out.add(new BeaconRow(rs.getString(1), UUID.fromString(rs.getString(2)),
                            new BlockPos(rs.getString(3), rs.getInt(4), rs.getInt(5), rs.getInt(6))));
                }
            }
            return out;
        });
    }

    public List<PileRow> loadPiles() throws SQLException {
        return read(() -> {
            List<PileRow> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT world, cx, cy, cz, type, count FROM piles")) {
                while (rs.next()) {
                    out.add(new PileRow(new CubePos(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                            rs.getString(5), rs.getLong(6)));
                }
            }
            return out;
        });
    }

    public Map<String, String> loadKv() throws SQLException {
        return read(() -> {
            Map<String, String> out = new HashMap<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT k, v FROM kv")) {
                while (rs.next()) out.put(rs.getString(1), rs.getString(2));
            }
            return out;
        });
    }

    // ------------------------------------------------------------------ writes

    private static void pos(PreparedStatement ps, int from, BlockPos p) throws SQLException {
        ps.setString(from, p.world());
        ps.setInt(from + 1, p.x());
        ps.setInt(from + 2, p.y());
        ps.setInt(from + 3, p.z());
    }

    private static void cube(PreparedStatement ps, int from, CubePos c) throws SQLException {
        ps.setString(from, c.world());
        ps.setInt(from + 1, c.x());
        ps.setInt(from + 2, c.y());
        ps.setInt(from + 3, c.z());
    }

    public void saveCube(CubeRow r) {
        write("claim cube " + r.cube(), c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT OR REPLACE INTO cubes VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                cube(ps, 1, r.cube());
                ps.setString(5, r.clan().toString());
                ps.setInt(6, r.core().x());
                ps.setInt(7, r.core().y());
                ps.setInt(8, r.core().z());
                ps.setLong(9, r.claimedAt());
                ps.executeUpdate();
            }
        });
    }

    public void deleteCube(CubePos cubePos) {
        write("unclaim cube " + cubePos, c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM cubes WHERE world = ? AND cx = ? AND cy = ? AND cz = ?")) {
                cube(ps, 1, cubePos);
                ps.executeUpdate();
            }
        });
    }

    public void saveGenerator(GenRow r) {
        write("save generator " + r.pos(), c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT OR REPLACE INTO generators VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                pos(ps, 1, r.pos());
                ps.setString(5, r.type());
                ps.setInt(6, r.durability());
                ps.setString(7, r.owner().toString());
                ps.setString(8, r.clan().toString());
                ps.setLong(9, r.placedAt());
                ps.executeUpdate();
            }
        });
    }

    public void deleteGenerator(BlockPos p) {
        deleteAt("generators", p);
    }

    public void saveProtection(ProtectionRow r) {
        write("save protection block " + r.pos(), c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT OR REPLACE INTO protection_blocks VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                pos(ps, 1, r.pos());
                ps.setString(5, r.type());
                ps.setInt(6, r.hits());
                ps.setString(7, r.clan().toString());
                ps.executeUpdate();
            }
        });
    }

    public void deleteProtection(BlockPos p) {
        deleteAt("protection_blocks", p);
    }

    private void deleteAt(String table, BlockPos p) {
        write("delete " + table + " " + p, c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM " + table + " WHERE world = ? AND x = ? AND y = ? AND z = ?")) {
                pos(ps, 1, p);
                ps.executeUpdate();
            }
        });
    }

    public void saveBeacon(BeaconRow r) {
        write("save beacon " + r.kind() + " " + r.owner(), c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO beacons VALUES (?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, r.kind());
                ps.setString(2, r.owner().toString());
                pos(ps, 3, r.pos());
                ps.executeUpdate();
            }
        });
    }

    public void deleteBeacon(String kind, UUID owner) {
        write("delete beacon " + kind + " " + owner, c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM beacons WHERE kind = ? AND owner = ?")) {
                ps.setString(1, kind);
                ps.setString(2, owner.toString());
                ps.executeUpdate();
            }
        });
    }

    /** Saves many pile counts at once (0 deletes the row). */
    public void savePiles(List<PileRow> rows) {
        if (rows.isEmpty()) return;
        List<PileRow> copy = List.copyOf(rows);
        write("save " + copy.size() + " pile(s)", c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try (PreparedStatement up = c.prepareStatement("INSERT OR REPLACE INTO piles VALUES (?, ?, ?, ?, ?, ?)");
                 PreparedStatement del = c.prepareStatement(
                         "DELETE FROM piles WHERE world = ? AND cx = ? AND cy = ? AND cz = ? AND type = ?")) {
                for (PileRow r : copy) {
                    if (r.count() <= 0) {
                        cube(del, 1, r.cube());
                        del.setString(5, r.type());
                        del.addBatch();
                    } else {
                        cube(up, 1, r.cube());
                        up.setString(5, r.type());
                        up.setLong(6, r.count());
                        up.addBatch();
                    }
                }
                up.executeBatch();
                del.executeBatch();
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(auto);
            }
        });
    }

    public void saveKv(String k, String v) {
        write("kv " + k, c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO kv VALUES (?, ?)")) {
                ps.setString(1, k);
                ps.setString(2, v);
                ps.executeUpdate();
            }
        });
    }

    /** Wipes every world-bound table (cubes, generators, protection, beacons, piles, turrets, mines): a new map. */
    public void wipeMap() {
        write("wipe map", c -> {
            try (Statement st = c.createStatement()) {
                for (String t : List.of("cubes", "generators", "gen_offline", "protection_blocks", "beacons", "piles", "turrets",
                        "landmines")) {
                    st.executeUpdate("DELETE FROM " + t);
                }
            }
        });
    }

    /** Map reset: every shield and shield cooldown. */
    public void clearShields() {
        write("clear shields", c -> {
            try (Statement st = c.createStatement()) {
                st.executeUpdate("DELETE FROM shields");
            }
        });
    }

    /** End of the season: the map tables plus storages, shields and player data. */
    public void wipeSeason() {
        wipeMap();
        write("wipe season", c -> {
            try (Statement st = c.createStatement()) {
                for (String t : List.of("gen_storage", "player_data", "shields", "kv")) st.executeUpdate("DELETE FROM " + t);
            }
        });
    }

    // ------------------------------------------------------------------ 0.2.0 rows

    public record StoredGen(UUID owner, String type, int durability, int count) {
    }

    public record ShieldRow(UUID clan, long activeUntil, long cooldownUntil) {
    }

    public record TurretRow(BlockPos pos, String type, int health, UUID clan, UUID owner) {
    }

    public record MineRow(BlockPos pos, String type, UUID clan, UUID owner) {
    }

    /** Positions of generators with offline generation. */
    public List<BlockPos> loadOfflineGens() throws SQLException {
        return read(() -> {
            List<BlockPos> out = new ArrayList<>();
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("SELECT world, x, y, z FROM gen_offline")) {
                while (rs.next()) out.add(new BlockPos(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)));
            }
            return out;
        });
    }

    public void saveOfflineGen(BlockPos p, boolean on) {
        write("offline gen " + p.text(), c -> {
            try (PreparedStatement ps = c.prepareStatement(on
                    ? "INSERT OR REPLACE INTO gen_offline VALUES (?, ?, ?, ?)"
                    : "DELETE FROM gen_offline WHERE world = ? AND x = ? AND y = ? AND z = ?")) {
                ps.setString(1, p.world());
                ps.setInt(2, p.x());
                ps.setInt(3, p.y());
                ps.setInt(4, p.z());
                ps.executeUpdate();
            }
        });
    }

    public List<StoredGen> loadStorage() throws SQLException {
        return read(() -> {
            List<StoredGen> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT owner, type, durability, count FROM gen_storage")) {
                while (rs.next()) {
                    out.add(new StoredGen(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getInt(3), rs.getInt(4)));
                }
            }
            return out;
        });
    }

    public void saveStored(StoredGen g) {
        write("gen storage " + g.owner(), c -> {
            if (g.count() <= 0) {
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM gen_storage WHERE owner = ? AND type = ? AND durability = ?")) {
                    ps.setString(1, g.owner().toString());
                    ps.setString(2, g.type());
                    ps.setInt(3, g.durability());
                    ps.executeUpdate();
                }
                return;
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO gen_storage VALUES (?, ?, ?, ?)")) {
                ps.setString(1, g.owner().toString());
                ps.setString(2, g.type());
                ps.setInt(3, g.durability());
                ps.setInt(4, g.count());
                ps.executeUpdate();
            }
        });
    }

    public Map<UUID, Map<String, String>> loadPlayerData() throws SQLException {
        return read(() -> {
            Map<UUID, Map<String, String>> out = new HashMap<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT uuid, k, v FROM player_data")) {
                while (rs.next()) {
                    out.computeIfAbsent(UUID.fromString(rs.getString(1)), x -> new HashMap<>())
                            .put(rs.getString(2), rs.getString(3));
                }
            }
            return out;
        });
    }

    public void savePlayerData(UUID player, String k, String v) {
        write("player data " + player + " " + k, c -> {
            if (v == null) {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM player_data WHERE uuid = ? AND k = ?")) {
                    ps.setString(1, player.toString());
                    ps.setString(2, k);
                    ps.executeUpdate();
                }
                return;
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO player_data VALUES (?, ?, ?)")) {
                ps.setString(1, player.toString());
                ps.setString(2, k);
                ps.setString(3, v);
                ps.executeUpdate();
            }
        });
    }

    public List<ShieldRow> loadShields() throws SQLException {
        return read(() -> {
            List<ShieldRow> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT clan, active_until, cooldown_until FROM shields")) {
                while (rs.next()) out.add(new ShieldRow(UUID.fromString(rs.getString(1)), rs.getLong(2), rs.getLong(3)));
            }
            return out;
        });
    }

    public void saveShield(ShieldRow r) {
        write("shield " + r.clan(), c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO shields VALUES (?, ?, ?)")) {
                ps.setString(1, r.clan().toString());
                ps.setLong(2, r.activeUntil());
                ps.setLong(3, r.cooldownUntil());
                ps.executeUpdate();
            }
        });
    }

    public List<TurretRow> loadTurrets() throws SQLException {
        return read(() -> {
            List<TurretRow> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT world, x, y, z, type, health, clan, owner FROM turrets")) {
                while (rs.next()) {
                    out.add(new TurretRow(new BlockPos(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                            rs.getString(5), rs.getInt(6), UUID.fromString(rs.getString(7)),
                            UUID.fromString(rs.getString(8))));
                }
            }
            return out;
        });
    }

    public void saveTurret(TurretRow r) {
        write("save turret " + r.pos(), c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO turrets VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                pos(ps, 1, r.pos());
                ps.setString(5, r.type());
                ps.setInt(6, r.health());
                ps.setString(7, r.clan().toString());
                ps.setString(8, r.owner().toString());
                ps.executeUpdate();
            }
        });
    }

    public void deleteTurret(BlockPos p) {
        deleteAt("turrets", p);
    }

    public List<MineRow> loadMines() throws SQLException {
        return read(() -> {
            List<MineRow> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT world, x, y, z, type, clan, owner FROM landmines")) {
                while (rs.next()) {
                    out.add(new MineRow(new BlockPos(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                            rs.getString(5), UUID.fromString(rs.getString(6)), UUID.fromString(rs.getString(7))));
                }
            }
            return out;
        });
    }

    public void saveMine(MineRow r) {
        write("save mine " + r.pos(), c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO landmines VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                pos(ps, 1, r.pos());
                ps.setString(5, r.type());
                ps.setString(6, r.clan().toString());
                ps.setString(7, r.owner().toString());
                ps.executeUpdate();
            }
        });
    }

    public void deleteMine(BlockPos p) {
        deleteAt("landmines", p);
    }

    // ------------------------------------------------------------------ 0.3.0: stats, profile, mail, vaults

    public record MailRow(long id, UUID receiver, UUID sender, String senderName, long sentAt, byte[] items) {
    }

    public Map<UUID, Map<String, Double>> loadStats() throws SQLException {
        return read(() -> {
            Map<UUID, Map<String, Double>> out = new HashMap<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT uuid, k, v FROM stats")) {
                while (rs.next()) {
                    out.computeIfAbsent(UUID.fromString(rs.getString(1)), x -> new HashMap<>())
                            .put(rs.getString(2), rs.getDouble(3));
                }
            }
            return out;
        });
    }

    public void saveStat(UUID player, String k, double v) {
        write("stat " + player + " " + k, c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO stats VALUES (?, ?, ?)")) {
                ps.setString(1, player.toString());
                ps.setString(2, k);
                ps.setDouble(3, v);
                ps.executeUpdate();
            }
        });
    }

    /** Many stats in one transaction. */
    public void saveStats(Map<UUID, Map<String, Double>> rows) {
        if (rows.isEmpty()) return;
        write("save stats of " + rows.size() + " player(s)", c -> {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO stats VALUES (?, ?, ?)")) {
                for (Map.Entry<UUID, Map<String, Double>> e : rows.entrySet()) {
                    for (Map.Entry<String, Double> s : e.getValue().entrySet()) {
                        ps.setString(1, e.getKey().toString());
                        ps.setString(2, s.getKey());
                        ps.setDouble(3, s.getValue());
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
                c.commit();
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(auto);
            }
        });
    }

    /** {@code stats.periods: false}: the daily / weekly / monthly copies are deleted. */
    public void deletePeriodStats() {
        write("delete period stats", c -> {
            try (Statement st = c.createStatement()) {
                st.executeUpdate("DELETE FROM stats WHERE k LIKE '%@%'");
            }
        });
    }

    public Map<UUID, Map<String, String>> loadProfiles() throws SQLException {
        return read(() -> {
            Map<UUID, Map<String, String>> out = new HashMap<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT uuid, k, v FROM profile")) {
                while (rs.next()) {
                    out.computeIfAbsent(UUID.fromString(rs.getString(1)), x -> new HashMap<>())
                            .put(rs.getString(2), rs.getString(3));
                }
            }
            return out;
        });
    }

    public void saveProfile(UUID player, String k, String v) {
        write("profile " + player + " " + k, c -> {
            if (v == null) {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM profile WHERE uuid = ? AND k = ?")) {
                    ps.setString(1, player.toString());
                    ps.setString(2, k);
                    ps.executeUpdate();
                }
                return;
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO profile VALUES (?, ?, ?)")) {
                ps.setString(1, player.toString());
                ps.setString(2, k);
                ps.setString(3, v);
                ps.executeUpdate();
            }
        });
    }

    public List<MailRow> loadMail() throws SQLException {
        return read(() -> {
            List<MailRow> out = new ArrayList<>();
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(
                    "SELECT id, receiver, sender, sender_name, sent_at, items FROM mail ORDER BY id")) {
                while (rs.next()) {
                    String sender = rs.getString(3);
                    out.add(new MailRow(rs.getLong(1), UUID.fromString(rs.getString(2)),
                            sender == null || sender.isEmpty() ? null : UUID.fromString(sender), rs.getString(4),
                            rs.getLong(5), rs.getBytes(6)));
                }
            }
            return out;
        });
    }

    public void saveMail(MailRow r) {
        write("mail " + r.id(), c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO mail VALUES (?, ?, ?, ?, ?, ?)")) {
                ps.setLong(1, r.id());
                ps.setString(2, r.receiver().toString());
                ps.setString(3, r.sender() == null ? "" : r.sender().toString());
                ps.setString(4, r.senderName());
                ps.setLong(5, r.sentAt());
                ps.setBytes(6, r.items());
                ps.executeUpdate();
            }
        });
    }

    public void deleteMail(long id) {
        write("mail delete " + id, c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM mail WHERE id = ?")) {
                ps.setLong(1, id);
                ps.executeUpdate();
            }
        });
    }

    /** One player vault, {@code null} when empty / never saved. Waits for the database thread. */
    /**
     * Runs {@code task} on the database thread and hands the result to {@code done} on the main thread (the main
     * thread never waits behind queued writes). {@code error} gets the failure instead.
     */
    public <T> void async(java.util.concurrent.Callable<T> task, java.util.function.Consumer<T> done,
                          java.util.function.Consumer<Throwable> error, org.bukkit.plugin.Plugin plugin) {
        try {
            executor.execute(() -> {
                try {
                    T v = task.call();
                    org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> done.accept(v));
                } catch (Throwable t) {
                    org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> error.accept(t));
                }
            });
        } catch (RejectedExecutionException ex) {
            error.accept(ex);
        }
    }

    /** Vault data, on the database thread ({@link #async}). */
    public byte[] queryVault(UUID player, int n) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT data FROM player_vaults WHERE uuid = ? AND n = ?")) {
            ps.setString(1, player.toString());
            ps.setInt(2, n);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    public byte[] loadVault(UUID player, int n) throws SQLException {
        return read(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT data FROM player_vaults WHERE uuid = ? AND n = ?")) {
                ps.setString(1, player.toString());
                ps.setInt(2, n);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getBytes(1) : null;
                }
            }
        });
    }

    public void saveVault(UUID player, int n, byte[] data) {
        write("vault " + player + " " + n, c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO player_vaults VALUES (?, ?, ?)")) {
                ps.setString(1, player.toString());
                ps.setInt(2, n);
                ps.setBytes(3, data);
                ps.executeUpdate();
            }
        });
    }
}
