package com.migration.transform;

import com.migration.error.ErrorLogRecord;
import com.migration.error.ErrorLogWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.UnsupportedEncodingException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

public class TransformUtils {

    private static final Logger log = LoggerFactory.getLogger(TransformUtils.class);

    private TransformUtils() {}

    public static String trim(String value) {
        if (value == null) return null;
        return value.trim();
    }

    public static Integer toInt(String serviceName, String tableName, String fieldName,
                                String value, ErrorLogWriter errorLog) {
        if (value == null) return null;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            log.warn("toInt failed: {}.{} value=[{}]", tableName, fieldName, value);
            errorLog.write(new ErrorLogRecord.Builder()
                    .serviceName(serviceName)
                    .tableName(tableName)
                    .fieldName(fieldName)
                    .actualValue(value)
                    .rule(TransformRule.TOINT_001)
                    .build());
            return null;
        }
    }

    public static LocalDate toDate(String serviceName, String tableName, String fieldName,
                                   String value, String pattern, ErrorLogWriter errorLog) {
        if (value == null) return null;
        try {
            return com.migration.util.DateUtils.parse(value, pattern);
        } catch (DateTimeParseException e) {
            log.warn("toDate failed: {}.{} value=[{}] pattern=[{}]", tableName, fieldName, value, pattern);
            errorLog.write(new ErrorLogRecord.Builder()
                    .serviceName(serviceName)
                    .tableName(tableName)
                    .fieldName(fieldName)
                    .actualValue(value)
                    .rule(TransformRule.TODATE_001)
                    .build());
            return null;
        }
    }

    public static String fixEncoding(String value) {
        if (value == null) return null;
        try {
            byte[] bytes = value.getBytes("MS932");
            return new String(bytes, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }

    public static String rejectIfNull(String serviceName, String tableName, String fieldName,
                                      String value, ErrorLogWriter errorLog) {
        if (value == null || value.trim().isEmpty()) {
            log.warn("rejectIfNull failed: {}.{}", tableName, fieldName);
            errorLog.write(new ErrorLogRecord.Builder()
                    .serviceName(serviceName)
                    .tableName(tableName)
                    .fieldName(fieldName)
                    .actualValue(value)
                    .rule(TransformRule.NOTNULL_001)
                    .build());
            return null;
        }
        return value;
    }

    public static String zeroPad(String value, int length) {
        if (value == null) return null;
        return com.migration.util.StringUtils.leftPad(value.trim(), length, '0');
    }

    public static String truncate(String value, int maxLength) {
        if (value == null) return null;
        if (value.length() <= maxLength) return value;
        return value.substring(0, maxLength);
    }
}
