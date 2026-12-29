package com.github.k1ritoz.vote2Sleep.managers;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.data.SleepVote;
import com.github.k1ritoz.vote2Sleep.utils.WorldIdentity;
import org.bukkit.Location;
import org.bukkit.World;

import java.io.File;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public class DatabaseManager {

    private final Vote2Sleep plugin;
    private final Object dbLock = new Object();
    private Connection connection;
    private volatile boolean enabled;

    public DatabaseManager(Vote2Sleep plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        synchronized (dbLock) {
            close();

            try {
                this.enabled = plugin.getConfigManager() != null && plugin.getConfigManager().isDatabaseEnabled();
            } catch (Exception e) {
                plugin.getLogger().warning("Could not check database configuration, disabling database: " + e.getMessage());
                this.enabled = false;
            }

            if (enabled) {
                initializeDatabase();
            } else {
                plugin.getLogger().info("Database is disabled in configuration");
            }
        }
    }

    private void initializeDatabase() {
        String dbType;
        try {
            dbType = plugin.getConfigManager().getDatabaseType();
        } catch (Exception e) {
            plugin.getLogger().severe("Failed to get database type from config: " + e.getMessage());
            this.enabled = false;
            return;
        }

        try {
            if ("SQLITE".equalsIgnoreCase(dbType)) {
                setupSQLite();
            } else {
                plugin.getLogger().warning("Unsupported database type: " + dbType + ". Only SQLITE is currently supported.");
                this.enabled = false;
                return;
            }

            createTables();
            plugin.getLogger().info("Database connection established (" + dbType + ")");

        } catch (Exception e) {
            plugin.getLogger().severe("Failed to initialize database: " + e.getMessage());
            this.enabled = false;
        }
    }

    private void setupSQLite() throws SQLException, ClassNotFoundException {
        File dataFolder = plugin.getDataFolder();
        if (!dataFolder.exists() && !dataFolder.mkdirs()) {
            throw new SQLException("Could not create plugin data folder: " + dataFolder.getAbsolutePath());
        }

        Class.forName("org.sqlite.JDBC");
        String url = "jdbc:sqlite:" + dataFolder.getAbsolutePath() + "/vote2sleep.db";
        connection = DriverManager.getConnection(url);
    }

    private void createTables() throws SQLException {
        String createSkipEventsTable = """
            CREATE TABLE IF NOT EXISTS skip_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                world_name TEXT NOT NULL,
                world_uuid TEXT NOT NULL,
                skip_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                voter_count INTEGER NOT NULL,
                skip_type TEXT NOT NULL
            )
        """;

        String createVotesTable = """
            CREATE TABLE IF NOT EXISTS votes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                skip_event_id INTEGER,
                player_uuid TEXT NOT NULL,
                player_name TEXT NOT NULL,
                vote_time TIMESTAMP NOT NULL,
                location_x REAL,
                location_y REAL,
                location_z REAL,
                FOREIGN KEY (skip_event_id) REFERENCES skip_events (id)
            )
        """;

        try (Statement stmt = connection.createStatement()) {
            stmt.execute(createSkipEventsTable);
            stmt.execute(createVotesTable);
        }
    }

    public void saveSkipEvent(World world, List<SleepVote> votes) {
        if (!enabled || world == null || votes == null) {
            return;
        }

        // Snapshot immutable data on calling thread before moving SQLite I/O off the main thread
        String worldKey = WorldIdentity.key(world);
        String worldUuid = world.getUID().toString();
        String skipType = determineSkipType(world);
        List<VoteRecord> snapshot = votes.stream().map(VoteRecord::from).toList();

        Runnable insertTask = () -> insertSkipEvent(worldKey, worldUuid, skipType, snapshot);
        if (plugin.getPlatformAdapter() != null) {
            plugin.getPlatformAdapter().runTaskAsync(insertTask);
        } else {
            insertTask.run();
        }
    }

    void insertSkipEvent(String worldKey, String worldUuid, String skipType, List<VoteRecord> votes) {
        synchronized (dbLock) {
            if (!enabled || connection == null) {
                return;
            }

            try {
                String insertSkipEvent = """
                    INSERT INTO skip_events (world_name, world_uuid, voter_count, skip_type)
                    VALUES (?, ?, ?, ?)
                """;

                int skipEventId;
                try (PreparedStatement stmt = connection.prepareStatement(insertSkipEvent, Statement.RETURN_GENERATED_KEYS)) {
                    stmt.setString(1, worldKey);
                    stmt.setString(2, worldUuid);
                    stmt.setInt(3, votes.size());
                    stmt.setString(4, skipType);

                    stmt.executeUpdate();

                    try (ResultSet keys = stmt.getGeneratedKeys()) {
                        if (keys.next()) {
                            skipEventId = keys.getInt(1);
                        } else {
                            plugin.getLogger().warning("Failed to get generated key for skip event");
                            return;
                        }
                    }
                }

                String insertVote = """
                    INSERT INTO votes (skip_event_id, player_uuid, player_name, vote_time, location_x, location_y, location_z)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                """;

                try (PreparedStatement stmt = connection.prepareStatement(insertVote)) {
                    for (VoteRecord vote : votes) {
                        stmt.setInt(1, skipEventId);
                        stmt.setString(2, vote.playerUuid().toString());
                        stmt.setString(3, vote.playerName());
                        stmt.setTimestamp(4, Timestamp.valueOf(vote.timestamp()));
                        stmt.setDouble(5, vote.x());
                        stmt.setDouble(6, vote.y());
                        stmt.setDouble(7, vote.z());

                        stmt.addBatch();
                    }
                    stmt.executeBatch();
                }

                if (plugin.getConfigManager() != null && plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().info("Saved skip event with " + votes.size() + " votes to database");
                }

            } catch (SQLException e) {
                plugin.getLogger().warning("Failed to save skip event to database: " + e.getMessage());
            }
        }
    }

    private String determineSkipType(World world) {
        boolean isNight = world.getTime() >= 12542 && world.getTime() <= 23459;
        boolean isStormy = world.hasStorm() || world.isThundering();

        if (isNight && isStormy) return "NIGHT_STORM";
        if (isNight) return "NIGHT";
        if (isStormy) return "STORM";
        return "UNKNOWN";
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void close() {
        synchronized (dbLock) {
            if (connection != null) {
                try {
                    if (!connection.isClosed()) {
                        connection.close();
                        plugin.getLogger().info("Database connection closed");
                    }
                } catch (SQLException e) {
                    plugin.getLogger().warning("Error closing database connection: " + e.getMessage());
                } finally {
                    connection = null;
                }
            }
        }
    }

    record VoteRecord(UUID playerUuid, String playerName, LocalDateTime timestamp, double x, double y, double z) {
        static VoteRecord from(SleepVote vote) {
            Location loc = vote.getLocation();
            double x = loc != null ? loc.getX() : 0.0;
            double y = loc != null ? loc.getY() : 0.0;
            double z = loc != null ? loc.getZ() : 0.0;
            return new VoteRecord(vote.getPlayerUUID(), vote.getPlayerName(), vote.getTimestamp(), x, y, z);
        }
    }
}
