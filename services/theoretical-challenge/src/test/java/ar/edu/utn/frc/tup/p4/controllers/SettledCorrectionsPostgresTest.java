package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

/**
 * CI-75 / HU20 / HU34: el mismo contrato HTTP sobre PostgreSQL migrado y el usuario real de aplicacion.
 * Hereda los casos de question_id compartido entre entregas, question_number y anonimato para abiertas y cortas,
 * junto con los accesos permitidos y denegados.
 *
 * <p>El contexto se descarta al terminar la clase y el pool es chico: todas las pruebas de PostgreSQL comparten un
 * mismo contenedor y un contexto en cache con su pool de 10 conexiones agotaba las del resto de la suite.</p>
 */
@EnabledIfDockerAvailable
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SettledCorrectionsPostgresTest extends SettledCorrectionsIntegrationTest {

    /**
     * Usa las migraciones y permisos de produccion; las pruebas revierten sus transacciones.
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

    /** {@inheritDoc} En PostgreSQL borra el dueno del esquema: teoricos_app no puede (HU20). */
    @Override
    protected void wipeCommittedRows(final List<String> tables) throws Exception {
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            statement.execute("UPDATE teoricos.items SET source_item_version_id = NULL, source_item_id = NULL");
            for (final String table : tables) {
                statement.execute("DELETE FROM teoricos." + table);
            }
        }
    }
}
