package com.migration.controller;

import com.migration.AppContext;
import com.migration.exception.ConfigurationException;
import com.migration.registry.ServiceFactory;
import com.migration.runner.MigrationRunner;
import com.migration.service.AbstractService;
import com.migration.ui.MigrationUI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MigrationController {

    private static final Logger log = LoggerFactory.getLogger(MigrationController.class);

    public static void main(String[] args) {
        AppContext ctx = AppContext.initialize();

        if (args.length > 0) {
            runCli(ctx, args);
            System.exit(0);
        } else {
            SwingUtilities.invokeLater(() -> new MigrationUI(ctx).show());
        }
    }

    private static void runCli(AppContext ctx, String[] args) {
        int step = -1;
        List<String> serviceNames = new ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            if ("--step".equals(args[i]) && i + 1 < args.length) {
                try {
                    step = Integer.parseInt(args[++i]);
                } catch (NumberFormatException e) {
                    throw new ConfigurationException("Invalid --step value: " + args[i]);
                }
            } else if ("--services".equals(args[i]) && i + 1 < args.length) {
                serviceNames.addAll(Arrays.asList(args[++i].split(",")));
            }
        }

        if (step < 1) {
            throw new ConfigurationException("Usage: --step <1|2|3> --services <ServiceName,...>");
        }

        log.info("CLI mode: step={} services={}", step, serviceNames);
        switch (step) {
            case 1:
                MigrationRunner.runStep1(buildServices(ctx, serviceNames));
                break;
            case 2:
                MigrationRunner.runStep2(buildServices(ctx, serviceNames));
                break;
            case 3:
                MigrationRunner.runStep3(ctx);
                break;
            default:
                throw new ConfigurationException("Unknown step: " + step);
        }
    }

    private static List<AbstractService> buildServices(AppContext ctx, List<String> serviceNames) {
        if (serviceNames.isEmpty()) {
            throw new ConfigurationException("Usage: --step <1|2> --services <ServiceName,...>");
        }
        List<AbstractService> services = new ArrayList<>();
        for (String name : serviceNames) {
            services.add(ServiceFactory.create(name.trim(), ctx));
        }
        return services;
    }
}
