package com.migration.service;

import com.migration.AppContext;
import com.migration.common.MigrationWrapper;
import com.migration.exception.MigrationException;
import com.migration.exception.PreconditionException;
import com.migration.log.MigrationLogger;
import com.migration.persistence.JdbcHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public abstract class AbstractService {

    protected final AppContext ctx;
    protected final Logger log = LoggerFactory.getLogger(getClass());

    protected AbstractService(AppContext ctx) {
        this.ctx = ctx;
    }

    protected int totalCount = 0;
    protected static final int BATCH_SIZE = 500;

    // orchestrator — wires lifecycle phases: precondition -> stream/transform/save -> postflight
    public final void run() {
        String serviceName = getClass().getSimpleName();
        LocalDateTime start = LocalDateTime.now();
        MigrationLogger migrationLogger = new MigrationLogger(ctx);
        log.info("Starting service: {}", serviceName);
        try {
            streamAndSave();
            migrationLogger.logDone(serviceName, start);
            log.info("Completed service: {}", serviceName);
        } catch (PreconditionException e) {
            log.warn("Precondition failed for [{}]: {}", serviceName, e.getMessage());
            migrationLogger.logFailed(serviceName, start, "PRECONDITION: " + e.getMessage());
        } catch (Exception e) {
            log.error("Service [{}] failed: {}", serviceName, e.getMessage(), e);
            migrationLogger.logFailed(serviceName, start, e.getMessage());
            throw new MigrationException("Service " + serviceName + " failed: " + e.getMessage(), e);
        }
    }

    private void streamAndSave() {
        String selectSql = JdbcHelper.loadSql(selectSqlPath());
        List<MigrationWrapper> batch = new ArrayList<>();
        totalCount = JdbcHelper.streamQuery(ctx.source, selectSql, BATCH_SIZE, rs -> {
            batch.add(transform(rs));
            if (batch.size() == BATCH_SIZE) {
                save(batch);
                batch.clear();
            }
        });
        if (!batch.isEmpty()) {
            save(batch);
        }
        log.info("Selected and saved {} rows", totalCount);
    }

    protected abstract String selectSqlPath();
    protected abstract MigrationWrapper transform(ResultSet rs) throws SQLException;
    protected abstract void save(List<MigrationWrapper> batch);
}