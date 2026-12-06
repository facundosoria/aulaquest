package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SharingScope;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

/** BAN-03 HU11/HU89: una baja sin confirmar se intercala con cada mutacion real sobre PostgreSQL. */
@EnabledIfDockerAvailable
@SpringBootTest
// Cierra su pool al terminar: cada clase con su DynamicPropertySource abre otro contra el mismo contenedor.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ItemMutationPostgresTest {
    @Autowired private ItemRepository items;
    @Autowired private ItemService service;
    @Autowired private ItemMarketplace marketplace;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper mapper;
    @Autowired private ContentComposer composer;
    @Autowired private ChallengeLifecycleService lifecycle;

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
    }

    @ParameterizedTest
    @ValueSource(strings = {"share", "withdraw", "edit"})
    @DisplayName("BAN-03 HU11/HU89 - la mutacion espera a la baja, relee y devuelve 404 sin resucitarla")
    void deletionCannotBeUndone(final String mutation) throws Exception {
        final String author = "ban03-" + mutation;
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, author, Instant.now());
        item.addVersion("Original", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", Instant.now());
        item.share(UUID.randomUUID(), SharingScope.ORGANIZATION, Instant.now());
        final long id = items.saveAndFlush(item).getId();
        final var request = mapper.readValue("""
                {"statement":"Editada","type":"TRUE_FALSE","payload":{},"criterion":{"correct_value":true}}
                """, ItemRequestDto.class);
        try (final var executor = Executors.newSingleThreadExecutor()) {
            final Future<Integer> result = new TransactionTemplate(transactions).execute(status -> {
                service.deleteItem(TestOrganizations.PRIMARY, id, author);
                final Future<Integer> pending = executor.submit(() -> {
                    try {
                        switch (mutation) {
                            case "share" -> marketplace.share(TestOrganizations.PRIMARY, id, author, SharingScope.PLATFORM);
                            case "withdraw" -> marketplace.withdraw(TestOrganizations.PRIMARY, id, author);
                            case "edit" -> service.updateItem(TestOrganizations.PRIMARY, id, request, author);
                            default -> throw new IllegalArgumentException(mutation);
                        }
                        return 200;
                    } catch (ResponseStatusException rejected) {
                        return rejected.getStatusCode().value();
                    }
                });
                final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                boolean waiting = false;
                while (!waiting && System.nanoTime() < deadline) {
                    jdbc.execute("select pg_stat_clear_snapshot()");
                    waiting = Boolean.TRUE.equals(jdbc.queryForObject(
                            "select exists (select 1 from pg_stat_activity where datname = current_database() "
                                    + "and wait_event_type = 'Lock' and pg_backend_pid() = any(pg_blocking_pids(pid)) "
                                    + "and query like '%items%')", Boolean.class));
                    if (!waiting) {
                        try {
                            TimeUnit.MILLISECONDS.sleep(20);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(interrupted);
                        }
                    }
                }
                assertThat(waiting).as("la mutacion realmente espera el lock de PostgreSQL").isTrue();
                return pending;
            });
            final int response = result.get(20, TimeUnit.SECONDS);
            assertSoftly(soft -> {
                soft.assertThat(response).isEqualTo(404);
                soft.assertThat(jdbc.queryForObject("select deleted_at is not null from teoricos.items where id = ?",
                        Boolean.class, id)).as("la baja sigue confirmada").isTrue();
                soft.assertThat(jdbc.queryForObject("select count(*) from teoricos.items where id = ? "
                        + "and deleted_at is null and sharing_id is not null", Integer.class, id)).as("catalogo").isZero();
                soft.assertThat(jdbc.queryForObject("select count(*) from teoricos.item_versions where item_id = ?",
                        Integer.class, id)).as("no crear una version despues de la baja").isEqualTo(1);
                soft.assertThat(jdbc.queryForObject("select count(*) from teoricos.item_audit where item_id = ? "
                        + "and operation = 'DELETE'", Integer.class, id)).as("auditar una sola baja").isEqualTo(1);
            });
        }
    }

    @Test
    @DisplayName("BAN-03 D23 - el PUT de una copia espera al desafio que tiene la edicion del cuestionario, sin deadlock")
    void copyEditWaitsForTheChallengeBeforeLockingTheQuestion() throws Exception {
        final String author = "ban03-orden";
        final ItemEntity bank = new ItemEntity(TestOrganizations.PRIMARY, author, Instant.now());
        bank.addVersion("Original", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", Instant.now());
        final long versionId = items.saveAndFlush(bank).getVersions().getFirst().getId();
        final UUID challenge = UUID.randomUUID();
        final UUID content = composer.compose(TestOrganizations.PRIMARY, author, new ComposeContentRequest(challenge,
                List.of(new ContentItemRequest(versionId, 1, new BigDecimal("100.00"))))).contentId();
        final long copy = jdbc.queryForObject("select v.item_id from teoricos.content_items ci "
                + "join teoricos.item_versions v on v.id = ci.item_version_id where ci.content_id = ?", Long.class, content);
        final var request = mapper.readValue("""
                {"statement":"Editada","type":"TRUE_FALSE","payload":{},"criterion":{"correct_value":true}}
                """, ItemRequestDto.class);
        final var direct = mapper.readValue("""
                {"statement":"Editada por PUT","type":"TRUE_FALSE","payload":{},"criterion":{"correct_value":true}}
                """, ItemRequestDto.class);
        final CountDownLatch locked = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        try (final var pool = Executors.newFixedThreadPool(2)) {
            // Como JpaContentEditor.edit con intentos: desafio primero y despues editEarlierCopies sobre la copia.
            final Future<?> quizEdit = pool.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                lifecycle.requireActive(challenge);
                locked.countDown();
                try {
                    proceed.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
                return service.updateItem(TestOrganizations.PRIMARY, copy, request, author);
            }));
            assertThat(locked.await(20, TimeUnit.SECONDS)).isTrue();
            final Future<?> directPut = pool.submit(() -> service.updateItem(TestOrganizations.PRIMARY, copy, direct,
                    author));
            assertThatThrownBy(() -> directPut.get(700, TimeUnit.MILLISECONDS))
                    .as("el PUT espera el desafio sin tomar antes la pregunta").isInstanceOf(TimeoutException.class);
            proceed.countDown();
            quizEdit.get(20, TimeUnit.SECONDS);
            directPut.get(20, TimeUnit.SECONDS);
        }
        try {
            assertThat(jdbc.queryForObject("select count(*) from teoricos.item_versions where item_id = ?",
                    Integer.class, copy)).as("los dos guardados crean su version").isEqualTo(3);
        } finally {
            // La base es compartida: sin el vinculo al banco, el cleanup de las otras clases puede borrar las versiones.
            try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
                statement.execute("UPDATE teoricos.items SET source_item_id = NULL, source_item_version_id = NULL "
                        + "WHERE id = " + copy);
            }
        }
    }
}
