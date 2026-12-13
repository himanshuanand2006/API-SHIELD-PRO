package com.apishield.gateway.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Normalizes Vercel Marketplace database/Redis environment variables (DATABASE_URL,
 * DATABASE_URL_UNPOOLED, REDIS_URL, KV_URL) into Spring Boot properties when explicit
 * SPRING_DATASOURCE_URL or SPRING_DATA_REDIS_* variables are absent.
 */
public class CloudDatabaseEnvPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> overrides = new LinkedHashMap<>();

        String explicitJdbc = environment.getProperty("SPRING_DATASOURCE_URL");
        String databaseUrl = firstNonBlank(
            environment.getProperty("DATABASE_URL"),
            environment.getProperty("POSTGRES_URL")
        );
        if (isBlank(explicitJdbc) && !isBlank(databaseUrl) && !databaseUrl.startsWith("jdbc:")) {
            JdbcInfo mainDb = parsePostgresUrl(databaseUrl.trim());
            if (mainDb != null) {
                String jdbcUrl = mainDb.jdbcUrl();
                if (jdbcUrl.contains("-pooler.") && !jdbcUrl.contains("prepareThreshold=")) {
                    jdbcUrl += (jdbcUrl.contains("?") ? "&" : "?") + "prepareThreshold=0";
                }
                overrides.put("spring.datasource.url", jdbcUrl);
                if (isBlank(environment.getProperty("SPRING_DATASOURCE_USERNAME")) && !isBlank(mainDb.username())) {
                    overrides.put("spring.datasource.username", mainDb.username());
                }
                if (isBlank(environment.getProperty("SPRING_DATASOURCE_PASSWORD")) && !isBlank(mainDb.password())) {
                    overrides.put("spring.datasource.password", mainDb.password());
                }
            }
        }

        String unpooledUrl = firstNonBlank(
            environment.getProperty("DATABASE_URL_UNPOOLED"),
            environment.getProperty("POSTGRES_URL_NON_POOLING")
        );
        if (isBlank(environment.getProperty("SPRING_FLYWAY_URL")) && !isBlank(unpooledUrl) && !unpooledUrl.startsWith("jdbc:")) {
            JdbcInfo flywayDb = parsePostgresUrl(unpooledUrl.trim());
            if (flywayDb != null) {
                overrides.put("spring.flyway.url", flywayDb.jdbcUrl());
                if (!isBlank(flywayDb.username())) {
                    overrides.put("spring.flyway.user", flywayDb.username());
                }
                if (!isBlank(flywayDb.password())) {
                    overrides.put("spring.flyway.password", flywayDb.password());
                }
            }
        }

        String explicitRedisUrl = environment.getProperty("SPRING_DATA_REDIS_URL");
        String explicitRedisHost = environment.getProperty("SPRING_DATA_REDIS_HOST");
        String managedRedisUrl = firstNonBlank(
            environment.getProperty("REDIS_URL"),
            environment.getProperty("KV_URL")
        );
        if (isBlank(explicitRedisUrl) && isBlank(explicitRedisHost) && !isBlank(managedRedisUrl)) {
            String trimmed = managedRedisUrl.trim();
            overrides.put("spring.data.redis.url", trimmed);
            if (trimmed.startsWith("rediss://")) {
                overrides.put("spring.data.redis.ssl.enabled", "true");
            }
        }

        if (!overrides.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource("cloudMarketplaceEnv", overrides));
        }
    }

    private JdbcInfo parsePostgresUrl(String rawUrl) {
        try {
            URI uri = URI.create(rawUrl);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equals("postgres") && !scheme.equals("postgresql"))) {
                return null;
            }
            String host = uri.getHost();
            if (isBlank(host)) {
                return null;
            }
            int port = uri.getPort();
            String path = uri.getPath() != null ? uri.getPath() : "";
            String query = uri.getRawQuery();
            StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(host);
            if (port > 0) {
                jdbc.append(':').append(port);
            }
            jdbc.append(path.isEmpty() ? "/postgres" : path);
            if (!isBlank(query)) {
                jdbc.append('?').append(query);
            }

            String user = null;
            String pass = null;
            String userInfo = uri.getRawUserInfo();
            if (!isBlank(userInfo)) {
                int colon = userInfo.indexOf(':');
                String rawUser = colon >= 0 ? userInfo.substring(0, colon) : userInfo;
                String rawPass = colon >= 0 ? userInfo.substring(colon + 1) : "";
                if (!rawUser.isEmpty()) {
                    user = URLDecoder.decode(rawUser, StandardCharsets.UTF_8);
                }
                if (!rawPass.isEmpty()) {
                    pass = URLDecoder.decode(rawPass, StandardCharsets.UTF_8);
                }
            }
            return new JdbcInfo(jdbc.toString(), user, pass);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String firstNonBlank(String a, String b) {
        if (!isBlank(a)) return a;
        if (!isBlank(b)) return b;
        return null;
    }

    private static boolean isBlank(String val) {
        return val == null || val.isBlank();
    }

    private record JdbcInfo(String jdbcUrl, String username, String password) {}
}
