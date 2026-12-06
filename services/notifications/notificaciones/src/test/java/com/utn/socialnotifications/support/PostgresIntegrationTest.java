package com.utn.socialnotifications.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base class for integration tests that need a real PostgreSQL with the Flyway migrations
 * applied and Hibernate in {@code validate} mode. Extend it and autowire what you need.
 *
 * <p>The container is a singleton: started on first use and deliberately never stopped. It cannot be
 * a {@code @Container} field, because the Testcontainers extension stops those when the class that
 * declares them finishes, while Spring keeps the context (and its datasource) cached for the next
 * class — the second test class to run would then talk to a container that no longer exists.
 * Testcontainers' Ryuk sidecar removes it when the JVM exits.</p>
 *
 * <p>Tests are skipped automatically when Docker is not available: the execution condition of
 * {@code @Testcontainers} runs before the context is created, so the container is never started.</p>
 */
@SpringBootTest
@ActiveProfiles("integration")
@Testcontainers(disabledWithoutDocker = true)
public abstract class PostgresIntegrationTest {

    /** PostgreSQL container shared by every test class that extends this one. */
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    /**
     * Starts the shared container on first use and points the datasource at it.
     *
     * @param registry registry Spring uses to override the datasource properties.
     */
    @DynamicPropertySource
    static void datasourceProperties(final DynamicPropertyRegistry registry) {
        if (!POSTGRES.isRunning()) {
            POSTGRES.start();
        }
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        // The shared test config pins spring.datasource.driverClassName to H2; override both spellings.
        registry.add("spring.datasource.driverClassName", POSTGRES::getDriverClassName);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }
}
