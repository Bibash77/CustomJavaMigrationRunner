package com.migration.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

public class ErrorLogWriter {

    private static final Logger log = LoggerFactory.getLogger(ErrorLogWriter.class);

    private static final String HEADER =
            "service_name,unique_id,table_name,field_name,actual_value,rule_code,rule_name,error_enum,source_row,timestamp";

    private final BufferedWriter writer;

    private ErrorLogWriter(BufferedWriter writer) {
        this.writer = writer;
    }

    public static ErrorLogWriter open() {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        File logsDir = new File("logs");
        if (!logsDir.exists()) logsDir.mkdirs();
        File file = new File(logsDir, "error_" + date + ".csv");
        try {
            BufferedWriter bw = new BufferedWriter(new FileWriter(file, true));
            if (file.length() == 0) {
                bw.write(HEADER);
                bw.newLine();
                bw.flush();
            }
            return new ErrorLogWriter(bw);
        } catch (IOException e) {
            throw new RuntimeException("Failed to open error log: " + file.getPath(), e);
        }
    }

    public synchronized void write(ErrorLogRecord record) {
        try {
            writer.write(record.toCsvLine());
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            log.warn("Failed to write error log record: {}", e.getMessage());
        }
    }

    public void close() {
        try {
            writer.flush();
            writer.close();
        } catch (IOException e) {
            log.warn("Failed to close error log writer: {}", e.getMessage());
        }
    }
}
