package com.migration.persistence;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;
import java.util.Properties;

public class DataSourceProvider {

    private DataSourceProvider() {}

    public static DataSource create(Properties props, String prefix) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(props.getProperty(prefix + ".db.url"));
        config.setUsername(props.getProperty(prefix + ".db.username"));
        config.setPassword(props.getProperty(prefix + ".db.password"));
        config.setMaximumPoolSize(Integer.parseInt(
                props.getProperty(prefix + ".db.pool.size", "5")));
        config.setAutoCommit(false);
        config.setConnectionTimeout(30000);
        config.setMaxLifetime(1800000);
        return new HikariDataSource(config);
    }
}
