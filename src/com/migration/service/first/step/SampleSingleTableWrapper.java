package com.migration.service.first.step;

import com.migration.common.MigrationWrapper;
import com.migration.model.SampleMaster;
import lombok.Data;

@Data
public class SampleSingleTableWrapper implements MigrationWrapper {
    private SampleMaster master;
}