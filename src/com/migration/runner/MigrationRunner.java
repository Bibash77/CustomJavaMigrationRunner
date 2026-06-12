package com.migration.runner;

import com.migration.AppContext;
import com.migration.exception.MigrationException;
import com.migration.service.AbstractService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

public class MigrationRunner {

    private static final Logger log = LoggerFactory.getLogger(MigrationRunner.class);

    private MigrationRunner() {}

    public static void runStep1(List<AbstractService> services) {
        runServices(services, "Step 1");
    }

    public static void runStep2(List<AbstractService> services) {
        runServices(services, "Step 2");
    }

    // Step 3 — custom post-processing, no service pipeline
    public static void runStep3(AppContext ctx) {
        // post processing logic. update the table max value
    }

    public static void runAll(List<AbstractService> step1, List<AbstractService> step2) {
        runStep1(step1);
        runStep2(step2);
    }

    private static void runServices(List<AbstractService> services, String stepLabel) {
        for (AbstractService service : services) {
            String name = service.getClass().getSimpleName();
            log.info("[{}] Starting service: {}", stepLabel, name);
            service.run();
            log.info("[{}] Done service: {}", stepLabel, name);
        }
    }
}
