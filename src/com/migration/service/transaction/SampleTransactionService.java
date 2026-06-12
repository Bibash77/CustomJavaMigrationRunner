package com.migration.service.transaction;

import com.migration.AppContext;
import com.migration.exception.PreconditionException;
import com.migration.model.SampleTransaction;
import com.migration.persistence.BatchInsertExecutor;
import com.migration.persistence.JdbcHelper;
import com.migration.service.AbstractService;
import com.migration.transform.TransformUtils;

import java.sql.Date;
import java.util.ArrayList;
import java.util.List;

public class SampleTransactionService extends AbstractService {

    private List<SampleTransaction> rows = new ArrayList<>();

    public SampleTransactionService(AppContext ctx) {
        super(ctx);
    }

    @Override
    protected void precondition() {
        String countSql = "SELECT COUNT(*) FROM sample_transaction_table";
        int count = JdbcHelper.queryCount(ctx.source, countSql);
        if (count == 0) {
            throw new PreconditionException("source table sample_transaction_table is empty");
        }
        log.info("Precondition passed: {} rows in source", count);
    }

    @Override
    protected void select() {
        String sql = JdbcHelper.loadSql("sql/transaction/sample_transaction_select.sql");
        JdbcHelper.streamQuery(ctx.source, sql, 500,
                rs -> new SampleTransaction(
                        rs.getString("id"),
                        rs.getString("master_id"),
                        rs.getString("description"),
                        rs.getDate("transaction_date") != null
                                ? rs.getDate("transaction_date").toLocalDate() : null
                ),
                row -> rows.add(row)
        );
        log.info("Selected {} rows from source", rows.size());
    }

    @Override
    protected void transform() {
        String svc   = getClass().getSimpleName();
        String table = "sample_transaction_table";
        for (SampleTransaction row : rows) {
            row.setDescription(TransformUtils.trim(row.getDescription()));
            row.setId(TransformUtils.rejectIfNull(svc, table, "id", row.getId(), ctx.errorLog));
            row.setMasterId(TransformUtils.rejectIfNull(svc, table, "master_id", row.getMasterId(), ctx.errorLog));
        }
        log.info("Transform complete");
    }

    @Override
    protected void save() {
        String sql = JdbcHelper.loadSql("sql/transaction/sample_transaction_insert.sql");
        BatchInsertExecutor.execute(ctx.target, sql, rows, (ps, row) -> {
            ps.setString(1, row.getId());
            ps.setString(2, row.getMasterId());
            ps.setString(3, row.getDescription());
            ps.setDate(4, row.getTransactionDate() != null
                    ? Date.valueOf(row.getTransactionDate()) : null);
        });
        log.info("Saved {} rows to target", rows.size());
    }

    @Override
    protected void postflight() {
        String countSql = "SELECT COUNT(*) FROM target_sample_transaction";
        int targetCount = JdbcHelper.queryCount(ctx.target, countSql);
        if (targetCount != rows.size()) {
            log.warn("Row count mismatch: source={} target={}", rows.size(), targetCount);
        } else {
            log.info("Postflight passed: {} rows", targetCount);
        }
    }
}
