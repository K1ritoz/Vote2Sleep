package com.github.k1ritoz.vote2Sleep.managers;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.config.ConfigurationManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DatabaseManagerTest {

    @TempDir
    Path tempDir;

    @Test
    void initializesSqliteAndPersistsSkipEvents() throws Exception {
        Vote2Sleep plugin = mock(Vote2Sleep.class);
        ConfigurationManager config = mock(ConfigurationManager.class);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("Vote2SleepTest"));
        when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
        when(plugin.getConfigManager()).thenReturn(config);
        when(config.isDatabaseEnabled()).thenReturn(true);
        when(config.getDatabaseType()).thenReturn("SQLITE");
        when(config.isDebugMode()).thenReturn(false);

        DatabaseManager db = new DatabaseManager(plugin);
        assertTrue(db.isEnabled());

        DatabaseManager.VoteRecord record = new DatabaseManager.VoteRecord(
                UUID.randomUUID(), "Steve", LocalDateTime.of(2026, 12, 29, 0, 0), 10.5, 64.0, -20.25);
        db.insertSkipEvent("minecraft:overworld", UUID.randomUUID().toString(), "NIGHT", List.of(record));
        db.close();

        String jdbcUrl = "jdbc:sqlite:" + tempDir.resolve("vote2sleep.db").toAbsolutePath();
        try (Connection conn = DriverManager.getConnection(jdbcUrl);
             Statement stmt = conn.createStatement()) {
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*), skip_type FROM skip_events")) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
                assertEquals("NIGHT", rs.getString(2));
            }
            try (ResultSet rs = stmt.executeQuery("SELECT player_name, location_x FROM votes")) {
                assertTrue(rs.next());
                assertEquals("Steve", rs.getString(1));
                assertEquals(10.5, rs.getDouble(2), 1e-6);
            }
        }
    }
}
