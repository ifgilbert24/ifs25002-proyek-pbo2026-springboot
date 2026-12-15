package org.delcom.ifs25002proyekpbo2026springboot.framework.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

@ConfigurationProperties(prefix = "siagap3k")
public class Siagap3kProperties {
    private static final Set<String> PLACEHOLDER_KEYS = Set.of(
            "key", "changeme", "your-key", "your_api_key", "placeholder", "nama-key"
    );

    private Db db = new Db();
    private String rootUsername = "admin";
    private String rootPassword = "";
    private boolean demoEnabled = true;
    private String demoAccessCode = "";
    private String rememberMeKey = "";
    private String uploadDir = "uploads";
    private String aiEndpoint = "";
    private String aiKey = "";
    private String aiModel = "";

    public static class Db {
        private String connection = "h2";
        private String host = "localhost";
        private int port = 5432;
        private String database = "siagap3k";
        private String username = "postgres";
        private String password = "";
        private String h2Url = "jdbc:h2:file:./data/siagap3k;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH";

        public String getConnection() {
            return connection;
        }

        public void setConnection(String connection) {
            this.connection = connection;
        }

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public String getDatabase() {
            return database;
        }

        public void setDatabase(String database) {
            this.database = database;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getH2Url() {
            return h2Url;
        }

        public void setH2Url(String h2Url) {
            this.h2Url = h2Url;
        }
    }

    public Db getDb() {
        return db;
    }

    public void setDb(Db db) {
        this.db = db;
    }

    public String getRootUsername() {
        return rootUsername;
    }

    public void setRootUsername(String rootUsername) {
        this.rootUsername = rootUsername;
    }

    public String getRootPassword() {
        return rootPassword;
    }

    public void setRootPassword(String rootPassword) {
        this.rootPassword = rootPassword;
    }

    public boolean isDemoEnabled() {
        return demoEnabled;
    }

    public void setDemoEnabled(boolean demoEnabled) {
        this.demoEnabled = demoEnabled;
    }

    public String getDemoAccessCode() {
        return demoAccessCode;
    }

    public void setDemoAccessCode(String demoAccessCode) {
        this.demoAccessCode = demoAccessCode;
    }

    public String getRememberMeKey() {
        return rememberMeKey;
    }

    public void setRememberMeKey(String rememberMeKey) {
        this.rememberMeKey = rememberMeKey;
    }

    public String getUploadDir() {
        return uploadDir;
    }

    public void setUploadDir(String uploadDir) {
        this.uploadDir = uploadDir;
    }

    public String getAiEndpoint() {
        return aiEndpoint;
    }

    public void setAiEndpoint(String aiEndpoint) {
        this.aiEndpoint = aiEndpoint;
    }

    public String getAiKey() {
        return aiKey;
    }

    public void setAiKey(String aiKey) {
        this.aiKey = aiKey;
    }

    public String getAiModel() {
        return aiModel;
    }

    public void setAiModel(String aiModel) {
        this.aiModel = aiModel;
    }

    public boolean isPostgres() {
        return db != null && "pgsql".equalsIgnoreCase(db.getConnection());
    }

    public String dbModeLabel() {
        return isPostgres() ? "PostgreSQL" : "H2 Lokal";
    }

    public boolean isAiConfigured() {
        if (aiEndpoint == null || aiEndpoint.isBlank() || aiKey == null || aiKey.isBlank()) {
            return false;
        }
        String trimmedKey = aiKey.trim().toLowerCase(Locale.ROOT);
        if (PLACEHOLDER_KEYS.contains(trimmedKey)) {
            return false;
        }
        try {
            URI uri = URI.create(aiEndpoint.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if ("https".equalsIgnoreCase(scheme)) {
                return host != null && !host.isBlank();
            }
            if ("http".equalsIgnoreCase(scheme)) {
                return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host);
            }
            return false;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
