package com.migration.runner;

import com.migration.service.AbstractService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public class MigrationRunner {

    private static final Logger log = LoggerFactory.getLogger(MigrationRunner.class);

    private MigrationRunner() {}

    public static void runStep1(List<AbstractService> services) {
        log.info("=== Step 1 START ===");
        runServices(services);
        log.info("=== Step 1 DONE ===");
    }

    public static void runStep2(List<AbstractService> services) {
        log.info("=== Step 2 START ===");
        runServices(services);
        log.info("=== Step 2 DONE ===");
    }

    public static void runAll(List<AbstractService> step1, List<AbstractService> step2) {
        log.info("=== Run All START ===");
        runStep1(step1);
        runStep2(step2);
        log.info("=== Run All DONE ===");
    }

    private static void runServices(List<AbstractService> services) {
        for (AbstractService service : services) {
            log.info("--- Service START: {} ---", service.getClass().getSimpleName());
            service.run();
            log.info("--- Service DONE: {} ---", service.getClass().getSimpleName());
        }
    }
}
