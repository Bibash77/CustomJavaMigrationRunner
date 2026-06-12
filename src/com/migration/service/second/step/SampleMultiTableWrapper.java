package com.migration.service.second.step;

import com.migration.common.MigrationWrapper;
import com.migration.model.SampleMaster;
import com.migration.model.SampleMultiTable;

public class SampleMultiTableWrapper implements MigrationWrapper {
    private SampleMaster master;
    private SampleMultiTable detail;
}