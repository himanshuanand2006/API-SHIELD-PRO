package com.apishield.gateway;

import com.apishield.gateway.config.CloudDatabaseEnvPostProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CloudDatabaseEnvPostProcessorTest {

    @Test
    void convertsVercelNeonAndUpstashUrlsWhenSpringVarsAreUnset() {
        MockEnvironment env = new MockEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("cloudTest", Map.of(
            "DATABASE_URL", "postgresql://neon_user:p%40ssword123@ep-demo-pooler.aws.neon.tech/neondb?sslmode=require",
            "DATABASE_URL_UNPOOLED", "postgresql://neon_user:p%40ssword123@ep-demo.aws.neon.tech/neondb?sslmode=require",
            "REDIS_URL", "rediss://default:secret_redis@demo.upstash.io:6379"
        )));

        new CloudDatabaseEnvPostProcessor().postProcessEnvironment(env, new SpringApplication());

        assertEquals(
            "jdbc:postgresql://ep-demo-pooler.aws.neon.tech/neondb?sslmode=require&prepareThreshold=0",
            env.getProperty("spring.datasource.url")
        );
        assertEquals(
            "jdbc:postgresql://ep-demo.aws.neon.tech/neondb?sslmode=require",
            env.getProperty("spring.flyway.url")
        );
        assertEquals("neon_user", env.getProperty("spring.datasource.username"));
        assertEquals("p@ssword123", env.getProperty("spring.datasource.password"));
        assertEquals("rediss://default:secret_redis@demo.upstash.io:6379", env.getProperty("spring.data.redis.url"));
        assertEquals("true", env.getProperty("spring.data.redis.ssl.enabled"));
    }

    @Test
    void preservesExplicitDockerComposeDatasourceAndRedisConfiguration() {
        MockEnvironment env = new MockEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("composeTest", Map.of(
            "SPRING_DATASOURCE_URL", "jdbc:postgresql://postgres:5432/apishield",
            "SPRING_DATA_REDIS_HOST", "redis",
            "DATABASE_URL", "postgresql://ignored:ignored@other/db",
            "REDIS_URL", "rediss://default:ignored@other:6379"
        )));

        new CloudDatabaseEnvPostProcessor().postProcessEnvironment(env, new SpringApplication());

        assertNull(env.getProperty("spring.datasource.url"));
        assertNull(env.getProperty("spring.data.redis.url"));
    }
}
