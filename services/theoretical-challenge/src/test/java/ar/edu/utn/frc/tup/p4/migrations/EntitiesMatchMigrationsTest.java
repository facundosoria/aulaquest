package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.Application;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * El reverso de {@link SchemaValidationStopsStartupTest}: aquel prueba que una
 * entidad inventada <em>frena</em> el arranque; este prueba que las entidades
 * <em>de verdad</em> lo dejan arrancar.
 *
 * <p>Hace falta porque los dos no se cubren entre si. Aquel test da por buena
 * cualquier {@code SchemaManagementException}, asi que seguiria en verde aunque
 * el desajuste fuera nuestro; y el resto de los tests corre sobre H2 con el
 * esquema que genera Hibernate y con Flyway apagado, donde una migracion mal
 * escrita no se nota. Entre los dos quedaba un hueco: nada comparaba las
 * entidades contra el esquema que crean las migraciones.</p>
 *
 * <p>Concretamente, esto es lo que se rompe si V6 y las entidades del contenido
 * se separan: un nombre de columna distinto, un tipo que no corresponde, una
 * tabla que la migracion no creo. Arranca con el usuario de aplicacion, igual
 * que produccion.</p>
 */
@EnabledIfDockerAvailable
class EntitiesMatchMigrationsTest {

    @Test
    void theRealEntitiesValidateAgainstTheMigratedSchema() {
        MigratedPostgres.start();

        SpringApplicationBuilder app = new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE);

        String[] args = {
                "--spring.datasource.url=" + MigratedPostgres.url(),
                "--spring.datasource.username=" + MigratedPostgres.APP_USER,
                "--spring.datasource.password=" + MigratedPostgres.APP_PASSWORD,
                "--spring.datasource.driverClassName=org.postgresql.Driver",
                "--spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
                "--spring.jpa.properties.hibernate.default_schema=" + MigratedPostgres.SCHEMA,
                "--spring.jpa.hibernate.ddl-auto=validate",
                // Las migraciones ya las aplico el helper con el usuario dueno.
                "--spring.flyway.enabled=false",
                "--eureka.client.enabled=false",
        };

        // Que el contexto levante ES la prueba: con validate, Hibernate compara
        // cada entidad contra el esquema y falla el arranque ante el primer
        // desajuste. Si este test se pone rojo, hay una migracion que no
        // acompano a una entidad (o al reves).
        try (ConfigurableApplicationContext context = app.run(args)) {
            assertNotNull(context.getBean(ar.edu.utn.frc.tup.p4.repositories.ContentRepository.class));
        }
    }
}
