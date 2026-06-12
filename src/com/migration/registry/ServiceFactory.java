package com.migration.registry;

import com.migration.AppContext;
import com.migration.exception.ConfigurationException;
import com.migration.service.AbstractService;
import com.migration.service.first.step.SampleSingleTableService;
import com.migration.service.second.step.SampleMultiTableSaveService;

public class ServiceFactory {

    private ServiceFactory() {}

    public static AbstractService create(String serviceName, AppContext ctx) {
        switch (serviceName) {
            case ServiceConstants.SAMPLE_SINGLE_TABLE_SERVICE:
                return new SampleSingleTableService(ctx);
            case ServiceConstants.SAMPLE_MULTI_TABLE_SAVE_SERVICE:
                return new SampleMultiTableSaveService(ctx);
            default:
                throw new ConfigurationException("Unknown service: " + serviceName);
        }
    }
}
