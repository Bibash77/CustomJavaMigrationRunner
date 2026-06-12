package com.migration.util;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

public class DateUtils {

    private DateUtils() {}

    public static LocalDate parse(String value, String pattern) {
        if (value == null || value.trim().isEmpty()) return null;
        return LocalDate.parse(value.trim(), DateTimeFormatter.ofPattern(pattern));
    }

    public static String format(LocalDate date, String pattern) {
        if (date == null) return null;
        return date.format(DateTimeFormatter.ofPattern(pattern));
    }
}
