package com.migration.service.second.step;

import com.migration.AppContext;
import com.migration.common.MigrationWrapper;
import com.migration.exception.MigrationException;
import com.migration.model.SampleMultiTable;
import com.migration.persistence.JdbcHelper;
import com.migration.service.AbstractService;
import com.migration.transform.TransformUtils;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class SampleMultiTableSaveService extends AbstractService {

    public SampleMultiTableSaveService(AppContext ctx) {
        super(ctx);
    }

    @Override
    protected String selectSqlPath() {
        return "sql/transaction/sample_transaction_select.sql";
    }

    // column names match aliases in SELECT sql file
    @Override
    protected SampleTransactionWrapper transform(ResultSet rs) throws SQLException {
        String svc   = getClass().getSimpleName();
        String table = "sample_transaction_table";

        SampleMultiTable row = new SampleMultiTable();
        // id is mandatory — reject and log if null/blank
        row.setId(TransformUtils.rejectIfNull(svc, table, "id", rs.getString("id"), ctx.errorLog));
        // master_id is mandatory — FK reference to SampleMaster, reject and log if null/blank
        row.setMasterId(TransformUtils.rejectIfNull(svc, table, "master_id", rs.getString("master_id"), ctx.errorLog));
        // description is optional — trim whitespace only
        row.setDescription(TransformUtils.trim(rs.getString("description")));
        // transaction_date converted from java.sql.Date to LocalDate, null-safe
        row.setTransactionDate(rs.getDate("transaction_date") != null
                ? rs.getDate("transaction_date").toLocalDate() : null);

        SampleTransactionWrapper wrapper = new SampleTransactionWrapper();
        wrapper.setTransaction(row);
        return wrapper;
    }

    @Override
    protected void save(List<MigrationWrapper> batch) {
        String insertSql = JdbcHelper.loadSql("sql/transaction/sample_transaction_insert.sql");
        // addBatch queues each row in memory, executeBatch sends all rows to Oracle in one network trip
        try (Connection conn = ctx.target.getConnection();
             PreparedStatement ps = conn.prepareStatement(insertSql)) {
            for (MigrationWrapper w : batch) {
                SampleMultiTable row = ((SampleTransactionWrapper) w).getTransaction();
                ps.setString(1, row.getId());
                ps.setString(2, row.getMasterId());
                ps.setString(3, row.getDescription());
                ps.setDate(4, row.getTransactionDate() != null
                        ? Date.valueOf(row.getTransactionDate()) : null);
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (SQLException e) {
            throw new MigrationException("Insert failed: " + e.getMessage(), e);
        }
        log.info("Saved batch of {} rows", batch.size());
    }
}
