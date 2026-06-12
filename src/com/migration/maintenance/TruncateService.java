package com.migration.maintenance;

import com.migration.AppContext;
import com.migration.exception.MigrationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

public class TruncateService {

    private static final Logger log = LoggerFactory.getLogger(TruncateService.class);

    private final AppContext ctx;

    public TruncateService(AppContext ctx) {
        this.ctx = ctx;
    }

    public void truncate(String group) {
        List<String> tables = TruncateRegistry.getTablesForGroup(group);
        for (String table : tables) {
            log.info("Truncating table: {}", table);
            try (Connection conn = ctx.target.getConnection()) {
                conn.setAutoCommit(true);
                try (Statement stmt = conn.createStatement()) {
                    stmt.execute("TRUNCATE TABLE " + table);
                }
                log.info("Truncated: {}", table);
            } catch (SQLException e) {
                throw new MigrationException("Failed to truncate table " + table + ": " + e.getMessage(), e);
            }
        }
    }
}
