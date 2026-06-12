package com.migration.log;

import com.migration.AppContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

public class MigrationLogger {

    private static final Logger log = LoggerFactory.getLogger(MigrationLogger.class);

    private static final String INSERT_SQL =
            "INSERT INTO migration_log (service_name, status, started_at, finished_at, duration_ms, error_message) " +
            "VALUES (?, ?, ?, ?, ?, ?)";

    private final String url;
    private final String username;
    private final String password;

    public MigrationLogger(AppContext ctx) {
        this.url      = ctx.props.getProperty("target.db.url");
        this.username = ctx.props.getProperty("target.db.username");
        this.password = ctx.props.getProperty("target.db.password");
    }

    public void logDone(String serviceName, LocalDateTime start) {
        writeLog(serviceName, "DONE", start, null);
    }

    public void logFailed(String serviceName, LocalDateTime start, String errorMessage) {
        writeLog(serviceName, "FAILED", start, errorMessage);
    }

    private void writeLog(String serviceName, String status, LocalDateTime start, String errorMessage) {
        LocalDateTime now = LocalDateTime.now();
        long durationMs = ChronoUnit.MILLIS.between(start, now);
        try (Connection conn = DriverManager.getConnection(url, username, password)) {
            conn.setAutoCommit(true);
            try (PreparedStatement ps = conn.prepareStatement(INSERT_SQL)) {
                ps.setString(1, serviceName);
                ps.setString(2, status);
                ps.setTimestamp(3, Timestamp.valueOf(start));
                ps.setTimestamp(4, Timestamp.valueOf(now));
                ps.setLong(5, durationMs);
                ps.setString(6, errorMessage != null && errorMessage.length() > 512
                        ? errorMessage.substring(0, 512) : errorMessage);
                ps.executeUpdate();
            }
        } catch (Exception e) {
            log.warn("Failed to write migration_log for service [{}]: {}", serviceName, e.getMessage());
        }
    }
}
