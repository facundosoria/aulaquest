package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

/**
 * Los casos borde de la audiencia sobre PostgreSQL migrado y con el usuario real de aplicacion: el mismo contrato que
 * {@link AudienceEdgeCasesIntegrationTest}, pero contra las migraciones de produccion y los permisos reales.
 *
 * <p>El contexto se descarta al terminar la clase, como en las demas pruebas de PostgreSQL.</p>
 */
@EnabledIfDockerAvailable
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AudienceEdgeCasesPostgresTest extends AudienceEdgeCasesIntegrationTest {

    /**
     * Usa las migraciones y permisos de produccion; las pruebas revierten sus transacciones.
     *
     * @param registry propiedades del contexto de prueba
     */
    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }
}
