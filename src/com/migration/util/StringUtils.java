package com.migration.util;

public class StringUtils {

    private StringUtils() {}

    public static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    public static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static String leftPad(String value, int length, char padChar) {
        if (value == null) value = "";
        if (value.length() >= length) return value;
        StringBuilder sb = new StringBuilder();
        for (int i = value.length(); i < length; i++) sb.append(padChar);
        sb.append(value);
        return sb.toString();
    }
}
