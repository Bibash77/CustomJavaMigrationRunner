package com.migration.persistence;

import com.migration.exception.MigrationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public class JdbcHelper {

    private static final Logger log = LoggerFactory.getLogger(JdbcHelper.class);

    private JdbcHelper() {}

    /**
     * Passes the ResultSet directly to the caller for the current row — caller
     * reads columns by name and does its own mapping/transform. No type
     * assumptions, no index mapping, no casting.
     */
    @FunctionalInterface
    public interface RowConsumer {
        void accept(ResultSet rs) throws SQLException;
    }

    /**
     * Streams sql using a forward-only, read-only cursor with setFetchSize(fetchSize),
     * so Oracle pages rows in chunks instead of materializing the whole result set.
     * Calls rowConsumer once per row, in order, then returns the total row count.
     */
    public static int streamQuery(DataSource ds, String sql, int fetchSize, RowConsumer rowConsumer) {
        int total = 0;
        try (Connection conn = ds.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql,
                     ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
            stmt.setFetchSize(fetchSize);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    rowConsumer.accept(rs);
                    total++;
                }
            }
        } catch (SQLException e) {
            throw new MigrationException("Query failed: " + e.getMessage(), e);
        }
        return total;
    }

    /** Runs a COUNT(*)-style query and returns the single integer result, or 0 if no row. */
    public static int queryCount(DataSource ds, String sql) {
        try (Connection conn = ds.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            if (rs.next()) return rs.getInt(1);
            return 0;
        } catch (SQLException e) {
            throw new MigrationException("Count query failed: " + e.getMessage(), e);
        }
    }

    /** Loads a .sql file from the classpath (copied in by the Ant build) and returns its trimmed contents. */
    public static String loadSql(String path) {
        try (InputStream in = JdbcHelper.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new MigrationException("SQL file not found on classpath: " + path);
            }
            return new String(readAllBytes(in), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            throw new MigrationException("Failed to load SQL file: " + path, e);
        }
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] data = new byte[4096];
        int n;
        while ((n = in.read(data, 0, data.length)) != -1) {
            buffer.write(data, 0, n);
        }
        return buffer.toByteArray();
    }
}
