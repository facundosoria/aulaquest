package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.ItemExportFilter;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** HU114 - Consulta y serializacion con JSONB real; p95 de 200 preguntas por formato, sin red externa. */
@EnabledIfDockerAvailable
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class ItemExportPostgresTest {
    private static final String TEACHER = "hu114-postgres-performance";
    private static final ItemExportFilter FILTER = new ItemExportFilter(null, null, null);
    private static final int ITEMS = 200;
    private static final int SAMPLES = 20;
    private static final int P95_INDEX = 18;
    private static final Duration BUDGET = Duration.ofMillis(1500);

    @Autowired private ItemRepository repository;
    @Autowired private ItemExportService exports;
    @Autowired private EntityManager entityManager;
    @Autowired private EntityManagerFactory factory;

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }

    @Test
    @DisplayName("HU114 performance - p95 menor a 1500 ms para 200 preguntas en cada formato, dos consultas fijas sin N+1")
    void twoHundredQuestionsInEachFormatWithinBudget() {
        final Instant now = Instant.parse("2026-10-21T12:00:00Z");
        final List<ItemEntity> items = new ArrayList<>();
        for (int index = 0; index < ITEMS; index++) {
            final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
            item.addVersion("Anterior " + index, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":false}", now);
            item.addVersion("¿Es válida la opción " + index + "? Código < > & = {}", ItemType.MULTIPLE_CHOICE,
                    "{\"options\":[\"Sí\",\"No\",\"Depende\"]}", "{\"correct_index\":0}", now);
            items.add(item);
        }
        repository.saveAllAndFlush(items);
        entityManager.clear();
        final var statistics = factory.unwrap(SessionFactory.class).getStatistics();
        for (final String format : List.of("csv", "xlsx", "json", "gift", "xml")) {
            // Calienta JIT, mapper y estrategia; el objetivo mide una aplicacion ya iniciada.
            exports.export(TestOrganizations.PRIMARY, format, FILTER, TEACHER, false);
            final long[] durations = new long[SAMPLES];
            for (int sample = 0; sample < SAMPLES; sample++) {
                entityManager.clear();
                statistics.clear();
                final long start = System.nanoTime();
                final var file = exports.export(TestOrganizations.PRIMARY, format, FILTER, TEACHER, false);
                durations[sample] = System.nanoTime() - start;
                assertThat(file.content()).isNotEmpty();
                // Las preguntas y, en una consulta para todas, sus categorias: el numero no crece con el archivo.
                assertThat(statistics.getPrepareStatementCount()).as("consultas para %s", format).isEqualTo(2);
                assertThat(statistics.getEntityInsertCount()).isZero();
                assertThat(statistics.getEntityUpdateCount()).isZero();
            }
            Arrays.sort(durations);
            assertThat(Duration.ofNanos(durations[P95_INDEX])).as("p95 de %s", format).isLessThan(BUDGET);
        }
    }
}
