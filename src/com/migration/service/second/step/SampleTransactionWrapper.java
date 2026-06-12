package com.migration.service.second.step;

import com.migration.common.MigrationWrapper;
import com.migration.model.SampleMultiTable;
import lombok.Data;

@Data
public class SampleTransactionWrapper implements MigrationWrapper {
    private SampleMultiTable transaction;
}
