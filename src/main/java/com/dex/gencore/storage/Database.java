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
        ExecutorService ex = Executors.newSingleThreadExecutor(r -> {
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
        }
        return c;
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

    /** Wipes every world-bound table (cubes, generators, protection, beacons, piles): a new map. */
    public void wipeMap() {
        write("wipe map", c -> {
            try (Statement st = c.createStatement()) {
                for (String t : List.of("cubes", "generators", "protection_blocks", "beacons", "piles")) {
                    st.executeUpdate("DELETE FROM " + t);
                }
            }
        });
    }
}
