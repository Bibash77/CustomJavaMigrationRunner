package com.migration.service.master;

import com.migration.AppContext;
import com.migration.exception.PreconditionException;
import com.migration.model.SampleMaster;
import com.migration.persistence.BatchInsertExecutor;
import com.migration.persistence.JdbcHelper;
import com.migration.service.AbstractService;
import com.migration.transform.TransformUtils;

import java.sql.Date;
import java.util.ArrayList;
import java.util.List;

public class SampleMasterService extends AbstractService {

    private List<SampleMaster> rows = new ArrayList<>();

    public SampleMasterService(AppContext ctx) {
        super(ctx);
    }

    @Override
    protected void precondition() {
        String countSql = "SELECT COUNT(*) FROM sample_master_table";
        int count = JdbcHelper.queryCount(ctx.source, countSql);
        if (count == 0) {
            throw new PreconditionException("source table sample_master_table is empty");
        }
        log.info("Precondition passed: {} rows in source", count);
    }

    @Override
    protected void select() {
        String sql = JdbcHelper.loadSql("sql/master/sample_master_select.sql");
        JdbcHelper.streamQuery(ctx.source, sql, 500,
                rs -> new SampleMaster(
                        rs.getString("id"),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getDate("created_date") != null
                                ? rs.getDate("created_date").toLocalDate() : null
                ),
                row -> rows.add(row)
        );
        log.info("Selected {} rows from source", rows.size());
    }

    @Override
    protected void transform() {
        String svc   = getClass().getSimpleName();
        String table = "sample_master_table";
        for (SampleMaster row : rows) {
            row.setCode(TransformUtils.trim(row.getCode()));
            row.setName(TransformUtils.trim(row.getName()));
            row.setId(TransformUtils.rejectIfNull(svc, table, "id", row.getId(), ctx.errorLog));
            row.setCode(TransformUtils.rejectIfNull(svc, table, "code", row.getCode(), ctx.errorLog));
        }
        log.info("Transform complete");
    }

    @Override
    protected void save() {
        String sql = JdbcHelper.loadSql("sql/master/sample_master_insert.sql");
        BatchInsertExecutor.execute(ctx.target, sql, rows, (ps, row) -> {
            ps.setString(1, row.getId());
            ps.setString(2, row.getCode());
            ps.setString(3, row.getName());
            ps.setDate(4, row.getCreatedDate() != null
                    ? Date.valueOf(row.getCreatedDate()) : null);
        });
        log.info("Saved {} rows to target", rows.size());
    }

    @Override
    protected void postflight() {
        String countSql = "SELECT COUNT(*) FROM target_sample_master";
        int targetCount = JdbcHelper.queryCount(ctx.target, countSql);
        if (targetCount != rows.size()) {
            log.warn("Row count mismatch: source={} target={}", rows.size(), targetCount);
        } else {
            log.info("Postflight passed: {} rows", targetCount);
        }
    }
}
