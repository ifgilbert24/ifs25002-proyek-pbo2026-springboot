package org.delcom.ifs25002proyekpbo2026springboot.framework.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.regex.Pattern;

@Configuration
public class DataSourceConfig {
    private static final Logger LOG = LoggerFactory.getLogger(DataSourceConfig.class);
    private static final Pattern SAFE_DB_NAME = Pattern.compile("^[a-zA-Z0-9_]+$");

    @Bean
    public DataSource dataSource(Siagap3kProperties properties) {
        Siagap3kProperties.Db db = properties.getDb();
        if (properties.isPostgres()) {
            ensurePostgresDatabaseExists(db);
            String url = "jdbc:postgresql://" + db.getHost() + ":" + db.getPort() + "/" + db.getDatabase();
            return DataSourceBuilder.create()
                    .driverClassName("org.postgresql.Driver")
                    .url(url)
                    .username(db.getUsername())
                    .password(db.getPassword())
                    .build();
        }
        return DataSourceBuilder.create()
                .driverClassName("org.h2.Driver")
                .url(db.getH2Url())
                .username("sa")
                .password("")
                .build();
    }

    private void ensurePostgresDatabaseExists(Siagap3kProperties.Db db) {
        String dbName = db.getDatabase();
        if (dbName == null || !SAFE_DB_NAME.matcher(dbName).matches()) {
            throw new IllegalArgumentException("Nama database PostgreSQL tidak valid: " + dbName);
        }
        String adminUrl = "jdbc:postgresql://" + db.getHost() + ":" + db.getPort() + "/postgres";
        try (Connection conn = DriverManager.getConnection(adminUrl, db.getUsername(), db.getPassword());
             PreparedStatement check = conn.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
            check.setString(1, dbName);
            try (ResultSet rs = check.executeQuery()) {
                if (!rs.next() && "siagap3k".equals(dbName)) {
                    try (Statement stmt = conn.createStatement()) {
                        stmt.execute("CREATE DATABASE siagap3k");
                    }
                }
            }
        } catch (SQLException ex) {
            LOG.debug("Pemeriksaan database maintenance dilewati: {}", ex.getMessage());
        }
    }
}
