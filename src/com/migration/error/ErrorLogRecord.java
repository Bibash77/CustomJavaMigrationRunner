package com.migration.error;

import com.migration.transform.TransformRule;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class ErrorLogRecord {

    private final String serviceName;
    private final String uniqueId;
    private final String tableName;
    private final String fieldName;
    private final String actualValue;
    private final String ruleCode;
    private final String ruleName;
    private final String errorEnum;
    private final String sourceRow;
    private final LocalDateTime timestamp;

    private ErrorLogRecord(Builder b) {
        this.serviceName = b.serviceName;
        this.uniqueId    = b.uniqueId;
        this.tableName   = b.tableName;
        this.fieldName   = b.fieldName;
        this.actualValue = b.actualValue;
        this.ruleCode    = b.ruleCode;
        this.ruleName    = b.ruleName;
        this.errorEnum   = b.errorEnum;
        this.sourceRow   = b.sourceRow;
        this.timestamp   = LocalDateTime.now();
    }

    public String toCsvLine() {
        return String.join(",",
                escape(serviceName),
                escape(uniqueId),
                escape(tableName),
                escape(fieldName),
                escape(actualValue),
                escape(ruleCode),
                escape(ruleName),
                escape(errorEnum),
                escape(sourceRow),
                escape(timestamp.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
        );
    }

    private String escape(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    public static class Builder {
        private String serviceName = "";
        private String uniqueId    = "";
        private String tableName   = "";
        private String fieldName   = "";
        private String actualValue = "";
        private String ruleCode    = "";
        private String ruleName    = "";
        private String errorEnum   = "";
        private String sourceRow   = "";

        public Builder serviceName(String v) { this.serviceName = v; return this; }
        public Builder uniqueId(String v)    { this.uniqueId = v;    return this; }
        public Builder tableName(String v)   { this.tableName = v;   return this; }
        public Builder fieldName(String v)   { this.fieldName = v;   return this; }
        public Builder actualValue(String v) { this.actualValue = v; return this; }
        public Builder sourceRow(String v)   { this.sourceRow = v;   return this; }

        public Builder rule(TransformRule rule) {
            this.ruleCode  = rule.code;
            this.ruleName  = rule.ruleName;
            this.errorEnum = rule.name();
            return this;
        }

        public ErrorLogRecord build() {
            return new ErrorLogRecord(this);
        }
    }
}
