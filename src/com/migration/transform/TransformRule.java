package com.migration.transform;

public enum TransformRule {

    TRIM_001("TRIM_001", "Trim whitespace"),
    TOINT_001("TOINT_001", "Convert to integer"),
    TODATE_001("TODATE_001", "Convert to date"),
    ENCODING_001("ENCODING_001", "Fix encoding"),
    NOTNULL_001("NOTNULL_001", "Not null check"),
    ZEROPAD_001("ZEROPAD_001", "Zero pad"),
    MAXLEN_001("MAXLEN_001", "Max length truncate");

    public final String code;
    public final String ruleName;

    TransformRule(String code, String ruleName) {
        this.code = code;
        this.ruleName = ruleName;
    }
}
