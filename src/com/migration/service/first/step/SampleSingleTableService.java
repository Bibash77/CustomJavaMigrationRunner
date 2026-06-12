package com.migration.service.first.step;

import com.migration.AppContext;
import com.migration.common.MigrationWrapper;
import com.migration.exception.MigrationException;
import com.migration.model.SampleMaster;
import com.migration.persistence.JdbcHelper;
import com.migration.service.AbstractService;
import com.migration.transform.TransformUtils;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class SampleSingleTableService extends AbstractService {

    public SampleSingleTableService(AppContext ctx) {
        super(ctx);
    }

    @Override
    protected String selectSqlPath() {
        return "sql/master/sample_master_select.sql";
    }

    // column names match aliases in SELECT sql file
    @Override
    protected SampleSingleTableWrapper transform(ResultSet rs) throws SQLException {
        String svc   = getClass().getSimpleName();
        String table = "sample_master_table";

        SampleMaster master = new SampleMaster();
        // id is mandatory — reject and log if null/blank
        master.setId(TransformUtils.rejectIfNull(svc, table, "id", rs.getString("id"), ctx.errorLog));
        // code is mandatory — trim then reject and log if null/blank
        master.setCode(TransformUtils.rejectIfNull(svc, table, "code", TransformUtils.trim(rs.getString("code")), ctx.errorLog));
        // name is optional — trim whitespace only
        master.setName(TransformUtils.trim(rs.getString("name")));
        // created_date converted from java.sql.Date to LocalDate, null-safe
        master.setCreatedDate(rs.getDate("created_date") != null
                ? rs.getDate("created_date").toLocalDate() : null);

        SampleSingleTableWrapper wrapper = new SampleSingleTableWrapper();
        wrapper.setMaster(master);
        return wrapper;
    }

    @Override
    protected void save(List<MigrationWrapper> batch) {
        String insertSql = JdbcHelper.loadSql("sql/master/sample_master_insert.sql");
        // addBatch queues each row in memory, executeBatch sends all rows to Oracle in one network trip
        try (Connection conn = ctx.target.getConnection();
             PreparedStatement ps = conn.prepareStatement(insertSql)) {
            for (MigrationWrapper w : batch) {
                SampleMaster row = ((SampleSingleTableWrapper) w).getMaster();
                ps.setString(1, row.getId());
                ps.setString(2, row.getCode());
                ps.setString(3, row.getName());
                ps.setDate(4, row.getCreatedDate() != null
                        ? Date.valueOf(row.getCreatedDate()) : null);
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (SQLException e) {
            throw new MigrationException("Insert failed: " + e.getMessage(), e);
        }
        log.info("Saved batch of {} rows", batch.size());
    }
}