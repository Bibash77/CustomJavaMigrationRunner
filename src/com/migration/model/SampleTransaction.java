package com.migration.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SampleTransaction {
    private String id;
    private String masterId;
    private String description;
    private LocalDate transactionDate;
}
