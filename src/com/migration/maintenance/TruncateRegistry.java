package com.migration.maintenance;

import com.migration.exception.ConfigurationException;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class TruncateRegistry {

    private static final List<String> MASTER_TABLES =
            Collections.unmodifiableList(Arrays.asList(
                    "target_sample_master"
            ));

    private static final List<String> TRANSACTION_TABLES =
            Collections.unmodifiableList(Arrays.asList(
                    "target_sample_transaction"
            ));

    private static final List<String> ALL_TABLES;

    static {
        List<String> all = new java.util.ArrayList<>();
        all.addAll(TRANSACTION_TABLES);
        all.addAll(MASTER_TABLES);
        ALL_TABLES = Collections.unmodifiableList(all);
    }

    private TruncateRegistry() {}

    public static List<String> getTablesForGroup(String group) {
        switch (group.toUpperCase()) {
            case "MASTER":      return MASTER_TABLES;
            case "TRANSACTION": return TRANSACTION_TABLES;
            case "ALL":         return ALL_TABLES;
            default:
                throw new ConfigurationException("Unknown truncate group: " + group);
        }
    }
}
