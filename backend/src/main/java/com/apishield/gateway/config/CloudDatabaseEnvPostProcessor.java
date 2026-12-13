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
 * Normalizes Vercel Marketplace database/Redis environment variables (DATABASE_URL, REDIS_URL, KV_URL)
 * into Spring Boot properties when explicit SPRING_DATASOURCE_URL or SPRING_DATA_REDIS_URL are absent.
 * Existing Docker Compose and local configurations remain unchanged.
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
            applyPostgresUrl(databaseUrl.trim(), environment, overrides);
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

    private void applyPostgresUrl(String rawUrl, ConfigurableEnvironment env, Map<String, Object> overrides) {
        try {
            URI uri = URI.create(rawUrl);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equals("postgres") && !scheme.equals("postgresql"))) {
                return;
            }
            String host = uri.getHost();
            if (isBlank(host)) {
                return;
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
            overrides.put("spring.datasource.url", jdbc.toString());

            String userInfo = uri.getRawUserInfo();
            if (!isBlank(userInfo)) {
                int colon = userInfo.indexOf(':');
                String user = colon >= 0 ? userInfo.substring(0, colon) : userInfo;
                String pass = colon >= 0 ? userInfo.substring(colon + 1) : "";
                if (isBlank(env.getProperty("SPRING_DATASOURCE_USERNAME")) && !user.isEmpty()) {
                    overrides.put("spring.datasource.username", URLDecoder.decode(user, StandardCharsets.UTF_8));
                }
                if (isBlank(env.getProperty("SPRING_DATASOURCE_PASSWORD")) && !pass.isEmpty()) {
                    overrides.put("spring.datasource.password", URLDecoder.decode(pass, StandardCharsets.UTF_8));
                }
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid URI falls back cleanly to standard Spring datasource configuration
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
}
