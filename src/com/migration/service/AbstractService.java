package com.migration.service;

import com.migration.AppContext;
import com.migration.exception.MigrationException;
import com.migration.exception.PreconditionException;
import com.migration.log.MigrationLogger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;

public abstract class AbstractService {

    protected final AppContext ctx;
    protected final Logger log = LoggerFactory.getLogger(getClass());

    protected AbstractService(AppContext ctx) {
        this.ctx = ctx;
    }

    public final void run() {
        String serviceName = getClass().getSimpleName();
        LocalDateTime start = LocalDateTime.now();
        MigrationLogger migrationLogger = new MigrationLogger(ctx);
        log.info("Starting service: {}", serviceName);
        try {
            precondition();
            select();
            transform();
            save();
            postflight();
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

    protected abstract void precondition();
    protected abstract void select();
    protected abstract void transform();
    protected abstract void save();
    protected abstract void postflight();
}
