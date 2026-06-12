package com.migration.persistence;

import com.migration.exception.MigrationException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

public class BatchInsertExecutor {

    private static final int BATCH_SIZE = 500;

    private BatchInsertExecutor() {}

    @FunctionalInterface
    public interface RowBinder<T> {
        void bind(PreparedStatement ps, T row) throws SQLException;
    }

    public static <T> void execute(DataSource target, String sql, List<T> rows, RowBinder<T> binder) {
        if (rows == null || rows.isEmpty()) return;
        try (Connection conn = target.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int count = 0;
            for (T row : rows) {
                binder.bind(ps, row);
                ps.addBatch();
                count++;
                if (count % BATCH_SIZE == 0) {
                    ps.executeBatch();
                    conn.commit();
                }
            }
            ps.executeBatch();
            conn.commit();
        } catch (SQLException e) {
            throw new MigrationException("Batch insert failed: " + e.getMessage(), e);
        }
    }
}
