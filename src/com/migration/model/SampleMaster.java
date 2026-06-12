package com.migration.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SampleMaster {
    private String id;
    private String code;
    private String name;
    private LocalDate createdDate;
}
