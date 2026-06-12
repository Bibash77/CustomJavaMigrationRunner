package com.migration.registry;

import com.migration.AppContext;
import com.migration.exception.ConfigurationException;
import com.migration.service.AbstractService;
import com.migration.service.master.SampleMasterService;
import com.migration.service.transaction.SampleTransactionService;

public class ServiceFactory {

    private ServiceFactory() {}

    public static AbstractService create(String name, AppContext ctx) {
        switch (name) {
            case ServiceConstants.SAMPLE_MASTER_SERVICE:
                return new SampleMasterService(ctx);
            case ServiceConstants.SAMPLE_TRANSACTION_SERVICE:
                return new SampleTransactionService(ctx);
            default:
                throw new ConfigurationException("Unknown service name: " + name);
        }
    }
}
