package ar.edu.utn.frc.tup.p4.reporting.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Points a Spring context at a real PostgreSQL with the production schema:
 * Flyway runs every migration (V20 included) and the report reads apply the
 * row level security context, as they do outside the tests.
 */
public final class ReportingPostgresTestProperties {

    /** Role V20 creates for report reads; PostgresTenantContext switches to it. */
    public static final String RLS_ROLE = "backoffice_rls";

    private ReportingPostgresTestProperties() {
    }

    /**
     * Registers the datasource, Flyway and report access properties.
     *
     * @param registry the registry of dynamic test properties
     * @param postgres the running PostgreSQL container
     */
    public static void register(DynamicPropertyRegistry registry, PostgreSQLContainer postgres) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        // Flyway owns the schema: Hibernate must not build tables without the V20 policies.
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.schemas", () -> "administration,reporting");
        registry.add("spring.flyway.default-schema", () -> "administration");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.flyway.out-of-order", () -> "true");
        registry.add("reporting.access.rls-enabled", () -> "true");
        registry.add("reporting.access.rls-role", () -> RLS_ROLE);
    }
}
