package com.limitflow.mfarmer.database;

import com.limitflow.mfarmer.MFarmer;
import com.limitflow.mfarmer.quest.QuestManager.QuestProgress;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class Database {

    private final MFarmer plugin;
    private HikariDataSource dataSource;
    private boolean isMySQL = false;

    private final ExecutorService async = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "mFarmer-DB");
        t.setDaemon(true);
        return t;
    });

    public Database(MFarmer plugin) {
        this.plugin = plugin;
        setupPool();
        createTables();
    }

    private void setupPool() {
        var cfg = plugin.getConfig();
        String type = cfg.getString("database.type", "sqlite").toLowerCase();
        HikariConfig config = new HikariConfig();

        if (type.equals("mysql")) {
            isMySQL = true;
            config.setJdbcUrl("jdbc:mysql://" +
                    cfg.getString("database.host", "localhost") + ":" +
                    cfg.getInt("database.port", 3306) + "/" +
                    cfg.getString("database.name", "mfarmer") +
                    "?useSSL=false&autoReconnect=true&characterEncoding=utf8&cachePrepStmts=true&prepStmtCacheSize=128&prepStmtCacheSqlLimit=1024&useServerPrepStmts=true");
            config.setUsername(cfg.getString("database.user", "root"));
            config.setPassword(cfg.getString("database.password", ""));
            config.setMaximumPoolSize(5);
            config.setMinimumIdle(2);
            config.setKeepaliveTime(30_000);
        } else {
            File file = new File(plugin.getDataFolder(), "database.db");
            config.setJdbcUrl("jdbc:sqlite:" + file.getAbsolutePath() +
                    "?journal_mode=WAL&synchronous=NORMAL&cache_size=2000&temp_store=MEMORY");
            config.setMaximumPoolSize(1);
        }

        config.setConnectionTimeout(8_000);
        config.setIdleTimeout(60_000);
        config.setMaxLifetime(300_000);
        config.setPoolName("mFarmerPool");
        dataSource = new HikariDataSource(config);
    }

    private Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    private void createTables() {
        try (Connection c = getConnection(); Statement s = c.createStatement()) {
            s.execute("""
                CREATE TABLE IF NOT EXISTS backpack_stats (
                    uuid VARCHAR(36) PRIMARY KEY,
                    extra_slots INT DEFAULT 0,
                    total_earned DOUBLE DEFAULT 0
                )
            """);
            s.execute("""
                CREATE TABLE IF NOT EXISTS local_boosts (
                    uuid VARCHAR(36) PRIMARY KEY,
                    multiplier DOUBLE DEFAULT 1.0,
                    end_time BIGINT DEFAULT 0
                )
            """);
            s.execute("""
                CREATE TABLE IF NOT EXISTS global_boost (
                    id INT PRIMARY KEY,
                    multiplier DOUBLE DEFAULT 1.0,
                    end_time BIGINT DEFAULT 0
                )
            """);
            s.execute("CREATE INDEX IF NOT EXISTS idx_earned ON backpack_stats(total_earned DESC)");
            s.execute("""
                CREATE TABLE IF NOT EXISTS crop_stats (
                    uuid VARCHAR(36) NOT NULL,
                    crop VARCHAR(32) NOT NULL,
                    harvested BIGINT DEFAULT 0,
                    PRIMARY KEY (uuid, crop)
                )
            """);
            s.execute("""
                CREATE TABLE IF NOT EXISTS quest_progress (
                    uuid VARCHAR(36) NOT NULL,
                    quest_id VARCHAR(64) NOT NULL,
                    period_key VARCHAR(16) NOT NULL,
                    progress INT DEFAULT 0,
                    completed TINYINT DEFAULT 0,
                    PRIMARY KEY (uuid, quest_id)
                )
            """);
            s.execute("""
                CREATE TABLE IF NOT EXISTS player_settings (
                    uuid VARCHAR(36) PRIMARY KEY,
                    auto_sell TINYINT DEFAULT 1
                )
            """);
        } catch (SQLException e) {
            plugin.getLogger().severe("Table error: " + e.getMessage());
        }
    }

    public void cleanupOldBoosts() {
        async.submit(() -> {
            long now = System.currentTimeMillis();
            try (Connection c = getConnection()) {
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM local_boosts WHERE end_time > 0 AND end_time < ?")) {
                    ps.setLong(1, now);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE global_boost SET multiplier=1.0, end_time=0 WHERE end_time > 0 AND end_time < ?")) {
                    ps.setLong(1, now);
                    ps.executeUpdate();
                }
            } catch (SQLException e) {
                plugin.getLogger().severe("cleanupOldBoosts: " + e.getMessage());
            }
        });
    }

    public int loadExtraSlots(UUID uuid) {
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT extra_slots FROM backpack_stats WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("loadExtraSlots: " + e.getMessage());
        }
        return 0;
    }

    public void saveExtraSlots(UUID uuid, int slots) {
        async.submit(() -> saveExtraSlotsSync(uuid, slots));
    }

    public void saveExtraSlotsSync(UUID uuid, int slots) {
        String sql = isMySQL
                ? "INSERT INTO backpack_stats (uuid, extra_slots, total_earned) VALUES (?, ?, 0) ON DUPLICATE KEY UPDATE extra_slots=?"
                : "INSERT INTO backpack_stats (uuid, extra_slots, total_earned) VALUES (?, ?, 0) ON CONFLICT(uuid) DO UPDATE SET extra_slots=excluded.extra_slots";
        try (Connection c = getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid.toString());
            ps.setInt(2, slots);
            if (isMySQL) ps.setInt(3, slots);
            ps.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("saveExtraSlots: " + e.getMessage());
        }
    }

    public void addEarnedBatch(Map<UUID, Double> batch) {
        if (batch.isEmpty()) return;
        String sql = isMySQL
                ? "INSERT INTO backpack_stats (uuid, extra_slots, total_earned) VALUES (?, 0, ?) ON DUPLICATE KEY UPDATE total_earned=total_earned+?"
                : "INSERT INTO backpack_stats (uuid, extra_slots, total_earned) VALUES (?, 0, ?) ON CONFLICT(uuid) DO UPDATE SET total_earned=total_earned+excluded.total_earned";
        async.submit(() -> {
            try (Connection c = getConnection();
                 PreparedStatement ps = c.prepareStatement(sql)) {
                c.setAutoCommit(false);
                for (Map.Entry<UUID, Double> entry : batch.entrySet()) {
                    ps.setString(1, entry.getKey().toString());
                    ps.setDouble(2, entry.getValue());
                    if (isMySQL) ps.setDouble(3, entry.getValue());
                    ps.addBatch();
                }
                ps.executeBatch();
                c.commit();
                c.setAutoCommit(true);
            } catch (SQLException e) {
                plugin.getLogger().severe("addEarnedBatch: " + e.getMessage());
            }
        });
    }

    public void addEarned(UUID uuid, double amount) {
        String sql = isMySQL
                ? "INSERT INTO backpack_stats (uuid, extra_slots, total_earned) VALUES (?, 0, ?) ON DUPLICATE KEY UPDATE total_earned=total_earned+?"
                : "INSERT INTO backpack_stats (uuid, extra_slots, total_earned) VALUES (?, 0, ?) ON CONFLICT(uuid) DO UPDATE SET total_earned=total_earned+excluded.total_earned";
        async.submit(() -> {
            try (Connection c = getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setDouble(2, amount);
                if (isMySQL) ps.setDouble(3, amount);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("addEarned: " + e.getMessage());
            }
        });
    }

    public double[] loadGlobalBoost() {
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT multiplier, end_time FROM global_boost WHERE id=1")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new double[]{rs.getDouble(1), rs.getDouble(2)};
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("loadGlobalBoost: " + e.getMessage());
        }
        return null;
    }

    public void saveGlobalBoost(double multiplier, long endTime) {
        String sql = isMySQL
                ? "INSERT INTO global_boost (id, multiplier, end_time) VALUES (1, ?, ?) ON DUPLICATE KEY UPDATE multiplier=?, end_time=?"
                : "INSERT INTO global_boost (id, multiplier, end_time) VALUES (1, ?, ?) ON CONFLICT(id) DO UPDATE SET multiplier=excluded.multiplier, end_time=excluded.end_time";
        async.submit(() -> {
            try (Connection c = getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setDouble(1, multiplier);
                ps.setLong(2, endTime);
                if (isMySQL) {
                    ps.setDouble(3, multiplier);
                    ps.setLong(4, endTime);
                }
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("saveGlobalBoost: " + e.getMessage());
            }
        });
    }

    public double[] loadLocalBoost(UUID uuid) {
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT multiplier, end_time FROM local_boosts WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new double[]{rs.getDouble(1), rs.getDouble(2)};
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("loadLocalBoost: " + e.getMessage());
        }
        return null;
    }

    public void saveLocalBoost(UUID uuid, double multiplier, long endTime) {
        String sql = isMySQL
                ? "INSERT INTO local_boosts (uuid, multiplier, end_time) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE multiplier=?, end_time=?"
                : "INSERT INTO local_boosts (uuid, multiplier, end_time) VALUES (?, ?, ?) ON CONFLICT(uuid) DO UPDATE SET multiplier=excluded.multiplier, end_time=excluded.end_time";
        async.submit(() -> {
            try (Connection c = getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setDouble(2, multiplier);
                ps.setLong(3, endTime);
                if (isMySQL) {
                    ps.setDouble(4, multiplier);
                    ps.setLong(5, endTime);
                }
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("saveLocalBoost: " + e.getMessage());
            }
        });
    }

    public Map<String, Long> loadCropStats(UUID uuid) {
        Map<String, Long> map = new HashMap<>();
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT crop, harvested FROM crop_stats WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) map.put(rs.getString(1), rs.getLong(2));
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("loadCropStats: " + e.getMessage());
        }
        return map;
    }

    public void addHarvestBatch(Map<UUID, Map<String, Integer>> batch) {
        if (batch.isEmpty()) return;
        String sql = isMySQL
                ? "INSERT INTO crop_stats (uuid, crop, harvested) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE harvested=harvested+?"
                : "INSERT INTO crop_stats (uuid, crop, harvested) VALUES (?, ?, ?) ON CONFLICT(uuid, crop) DO UPDATE SET harvested=harvested+excluded.harvested";
        async.submit(() -> {
            try (Connection c = getConnection();
                 PreparedStatement ps = c.prepareStatement(sql)) {
                c.setAutoCommit(false);
                for (Map.Entry<UUID, Map<String, Integer>> entry : batch.entrySet()) {
                    for (Map.Entry<String, Integer> crop : entry.getValue().entrySet()) {
                        ps.setString(1, entry.getKey().toString());
                        ps.setString(2, crop.getKey());
                        ps.setLong(3, crop.getValue());
                        if (isMySQL) ps.setLong(4, crop.getValue());
                        ps.addBatch();
                    }
                }
                ps.executeBatch();
                c.commit();
                c.setAutoCommit(true);
            } catch (SQLException e) {
                plugin.getLogger().severe("addHarvestBatch: " + e.getMessage());
            }
        });
    }

    public List<QuestProgress> loadQuestProgress(UUID uuid) {
        List<QuestProgress> list = new ArrayList<>();
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT quest_id, period_key, progress, completed FROM quest_progress WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new QuestProgress(
                            rs.getString(1), rs.getString(2), rs.getInt(3), rs.getInt(4) == 1));
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("loadQuestProgress: " + e.getMessage());
        }
        return list;
    }

    public void saveQuestProgress(UUID uuid, QuestProgress row) {
        String sql = isMySQL
                ? "INSERT INTO quest_progress (uuid, quest_id, period_key, progress, completed) VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE period_key=?, progress=?, completed=?"
                : "INSERT INTO quest_progress (uuid, quest_id, period_key, progress, completed) VALUES (?, ?, ?, ?, ?) ON CONFLICT(uuid, quest_id) DO UPDATE SET period_key=excluded.period_key, progress=excluded.progress, completed=excluded.completed";
        async.submit(() -> {
            try (Connection c = getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, row.questId());
                ps.setString(3, row.periodKey());
                ps.setInt(4, row.progress());
                ps.setInt(5, row.completed() ? 1 : 0);
                if (isMySQL) {
                    ps.setString(6, row.periodKey());
                    ps.setInt(7, row.progress());
                    ps.setInt(8, row.completed() ? 1 : 0);
                }
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("saveQuestProgress: " + e.getMessage());
            }
        });
    }

    public boolean loadAutoSell(UUID uuid) {
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT auto_sell FROM player_settings WHERE uuid=?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1) != 0;
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("loadAutoSell: " + e.getMessage());
        }
        return true;
    }

    public void saveAutoSell(UUID uuid, boolean enabled) {
        String sql = isMySQL
                ? "INSERT INTO player_settings (uuid, auto_sell) VALUES (?, ?) ON DUPLICATE KEY UPDATE auto_sell=?"
                : "INSERT INTO player_settings (uuid, auto_sell) VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET auto_sell=excluded.auto_sell";
        async.submit(() -> {
            try (Connection c = getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, enabled ? 1 : 0);
                if (isMySQL) ps.setInt(3, enabled ? 1 : 0);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().severe("saveAutoSell: " + e.getMessage());
            }
        });
    }

    public List<TopEntry> getTopEntries(int limit) {
        List<TopEntry> list = new ArrayList<>();
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT uuid, total_earned FROM backpack_stats ORDER BY total_earned DESC LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new TopEntry(UUID.fromString(rs.getString(1)), rs.getDouble(2)));
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("getTopEntries: " + e.getMessage());
        }
        return list;
    }

    public void close() {

        async.shutdown();
        try { async.awaitTermination(3, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        if (dataSource != null && !dataSource.isClosed()) dataSource.close();
    }

    public record TopEntry(UUID uuid, double earned) {}
}
