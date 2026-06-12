package com.migration.persistence;

import com.migration.exception.MigrationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public class JdbcHelper {

    private static final Logger log = LoggerFactory.getLogger(JdbcHelper.class);

    private JdbcHelper() {}

    @FunctionalInterface
    public interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    @FunctionalInterface
    public interface RowConsumer<T> {
        void accept(T row) throws SQLException;
    }

    public static <T> void streamQuery(DataSource ds, String sql, int fetchSize,
                                       RowMapper<T> mapper, RowConsumer<T> consumer) {
        try (Connection conn = ds.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = executeQuery(stmt, sql, fetchSize)) {
            while (rs.next()) {
                consumer.accept(mapper.map(rs));
            }
        } catch (SQLException e) {
            throw new MigrationException("Query failed: " + e.getMessage(), e);
        }
    }

    private static ResultSet executeQuery(Statement stmt, String sql, int fetchSize) throws SQLException {
        stmt.setFetchSize(fetchSize);
        return stmt.executeQuery(sql);
    }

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
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) {
            buf.write(chunk, 0, n);
        }
        return buf.toByteArray();
    }
}
