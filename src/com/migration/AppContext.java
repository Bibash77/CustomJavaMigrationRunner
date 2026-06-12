package com.migration;

import com.migration.error.ErrorLogWriter;
import com.migration.exception.ConfigurationException;
import com.migration.persistence.DataSourceProvider;

import javax.sql.DataSource;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public class AppContext {

    public final DataSource source;
    public final DataSource target;
    public final Properties props;
    public final ErrorLogWriter errorLog;

    private AppContext(DataSource source, DataSource target, Properties props, ErrorLogWriter errorLog) {
        this.source   = source;
        this.target   = target;
        this.props    = props;
        this.errorLog = errorLog;
    }

    public static AppContext initialize() {
        Properties props = loadProperties();
//        DataSource source = DataSourceProvider.create(props, "source");
//        DataSource target = DataSourceProvider.create(props, "target");

        DataSource source = null;
        DataSource target = null;
        ErrorLogWriter errorLog = ErrorLogWriter.open();
        Runtime.getRuntime().addShutdownHook(new Thread(errorLog::close));
        return new AppContext(source, target, props, errorLog);
    }

    private static Properties loadProperties() {
        Properties props = new Properties();
        try (InputStream in = new FileInputStream("config/app.properties")) {
            props.load(in);
        } catch (IOException e) {
            throw new ConfigurationException("Failed to load config/app.properties: " + e.getMessage());
        }
        return props;
    }
}
