package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.SharingScope;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyRequest;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU89 - El marketplace contra PostgreSQL de verdad.
 *
 * <p><strong>Necesita Docker.</strong> Lo que se prueba depende de PostgreSQL: los CHECK y el
 * indice unico parcial de la migracion, la busqueda con {@code translate}, el {@code FOR UPDATE}
 * con {@code LIMIT} y dos copias simultaneas al mismo destino. Sin Docker JUnit lo saltea.</p>
 *
 * <p>Usa un pool chico y cierra su contexto al terminar, como los otros tests de carrera: el
 * PostgreSQL de los tests es uno solo.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MarketplacePostgresTest {

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    private static final String AUTHOR = "teacher-hu89-pg";
    private static final UUID TARGET = UUID.fromString("b6a1b4c3-0000-0000-8000-000000000089");

    /** Cuantas copias del mismo destino se largan juntas. */
    private static final int COPIES = 2;

    /** Cuanto se espera, como mucho, a que terminen. */
    private static final long TIMEOUT_SECONDS = 30;

    /** unique_violation y check_violation: se compara el codigo, no el texto. */
    private static final String UNIQUE_VIOLATION = "23505";
    private static final String CHECK_VIOLATION = "23514";

    @Autowired
    private ItemService items;
    @Autowired
    private ContentComposer composer;
    @Autowired
    private ContentMarketplace contents;
    @Autowired
    private ItemMarketplace catalog;
    @Autowired
    private JdbcTemplate jdbc;

    private final List<UUID> challenges = new ArrayList<>();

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
        // Una conexion por copia simultanea, y ninguna de mas mientras el contexto vive.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> String.valueOf(COPIES + 1));
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }

    @AfterEach
    void cleanUp() throws SQLException {
        // El usuario de aplicacion no puede borrar (HU20): limpia el dueno.
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            for (final UUID challenge : challenges) {
                statement.execute("DELETE FROM teoricos.content_copies WHERE new_challenge_id = '" + challenge + "'");
                statement.execute("DELETE FROM teoricos.outbox_event WHERE kafka_key = '" + challenge + "'");
                statement.execute("DELETE FROM teoricos.challenge_owner WHERE challenge_id = '" + challenge + "'");
            }
            for (final String author : List.of(TARGET.toString(), AUTHOR)) {
                statement.execute("DELETE FROM teoricos.content_items WHERE content_id IN "
                        + "(SELECT id FROM teoricos.contents WHERE author_id = '" + author + "')");
                statement.execute("DELETE FROM teoricos.contents WHERE author_id = '" + author + "'");
                statement.execute("DELETE FROM teoricos.item_audit WHERE author_id = '" + author + "'");
            }
            // Primero las copias (de contenido y del catalogo), despues las preguntas de las que salieron.
            for (final String kind : List.of("source_item_id IS NOT NULL OR marketplace_source_item_id IS NOT NULL",
                    "source_item_id IS NULL AND marketplace_source_item_id IS NULL")) {
                for (final String author : List.of(TARGET.toString(), AUTHOR)) {
                    final String filter = "author_id = '" + author + "' AND (" + kind + ")";
                    statement.execute("DELETE FROM teoricos.item_versions WHERE item_id IN "
                            + "(SELECT id FROM teoricos.items WHERE " + filter + ")");
                    statement.execute("DELETE FROM teoricos.items WHERE " + filter);
                }
            }
        }
    }

    @Test
    @DisplayName("HU89 CA1 + CA2 - dos copias identicas simultaneas al mismo destino dejan una sola: una recibe 201 "
            + "y la otra 200 con la misma copia")
    void simultaneousCopiesToTheSameDestinationLeaveOne() throws Exception {
        final UUID source = composedChallenge();
        final String revision = contents.describe(source).sourceRevision();
        final UUID destination = challenge();
        final ContentCopyRequest request = new ContentCopyRequest(revision, destination, TARGET);

        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(COPIES);
        final List<Future<HttpStatus>> results = new ArrayList<>();
        try {
            final Callable<HttpStatus> copyOnce = () -> {
                start.await();
                try {
                    return contents.copy(source, request).created() ? HttpStatus.CREATED : HttpStatus.OK;
                } catch (ResponseStatusException ex) {
                    return HttpStatus.valueOf(ex.getStatusCode().value());
                }
            };
            for (int i = 0; i < COPIES; i++) {
                results.add(pool.submit(copyOnce));
            }
            start.countDown();
            final List<HttpStatus> done = new ArrayList<>();
            for (final Future<HttpStatus> result : results) {
                done.add(result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            assertThat(done).as("el contrato promete 200 para un pedido identico, tambien si llega a la vez")
                    .containsExactlyInAnyOrder(HttpStatus.CREATED, HttpStatus.OK);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, count("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?", destination));
        assertTrue(contents.findCopy(destination).isPresent());
    }

    @Test
    @DisplayName("HU89 CA8 - un doble clic simultaneo en copiar una pregunta deja una sola copia: 201 y 200 con la misma")
    void simultaneousQuestionCopiesLeaveOne() throws Exception {
        final ItemResponseDto shared = items.createItem(TestOrganizations.PRIMARY, question("Doble clic"), AUTHOR, COURSE);
        catalog.share(TestOrganizations.PRIMARY, shared.getItemId(), AUTHOR, SharingScope.ORGANIZATION);

        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(COPIES);
        final List<Future<ItemMarketplace.Copy>> results = new ArrayList<>();
        final List<ItemMarketplace.Copy> done = new ArrayList<>();
        try {
            for (int i = 0; i < COPIES; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return catalog.copy(TestOrganizations.PRIMARY, shared.getItemId(), TARGET.toString(), COURSE);
                }));
            }
            start.countDown();
            for (final Future<ItemMarketplace.Copy> result : results) {
                done.add(result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(done).extracting(ItemMarketplace.Copy::created).containsExactlyInAnyOrder(true, false);
        assertThat(done).extracting(copy -> copy.item().getItemId()).containsOnly(done.getFirst().item().getItemId());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM teoricos.items WHERE author_id = ? "
                + "AND marketplace_source_version_id = ?", Integer.class, TARGET.toString(), shared.getItemVersionId()));
    }

    @Test
    @DisplayName("HU89 CA3 - la revision vencida se rechaza tambien contra PostgreSQL, sin dejar el dueno reclamado")
    void aStaleRevisionLeavesNothing() throws Exception {
        final UUID source = composedChallenge();
        final UUID destination = challenge();

        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> contents.copy(source, new ContentCopyRequest("sha256:vieja", destination, TARGET)));

        assertEquals(HttpStatus.CONFLICT, rejected.getStatusCode());
        assertEquals(0, count("SELECT count(*) FROM teoricos.challenge_owner WHERE challenge_id = ?", destination));
    }

    @Test
    @DisplayName("HU89 CA7 - el catalogo busca sin acentos ni mayusculas y ordena por publicacion contra PostgreSQL")
    void theCatalogSearchesWithoutAccents() {
        final ItemResponseDto older = items.createItem(TestOrganizations.PRIMARY, question("Que es una función pura?"), AUTHOR, COURSE);
        final ItemResponseDto newer = items.createItem(TestOrganizations.PRIMARY, question("Que es una FUNCION de orden superior?"), AUTHOR, COURSE);
        catalog.share(TestOrganizations.PRIMARY, older.getItemId(), AUTHOR, SharingScope.ORGANIZATION);
        catalog.share(TestOrganizations.PRIMARY, newer.getItemId(), AUTHOR, SharingScope.ORGANIZATION);

        assertThat(catalog.search(TestOrganizations.PRIMARY, null, "funcion", AUTHOR, 0, 20).content())
                .extracting(row -> row.itemId())
                .containsExactly(newer.getItemId(), older.getItemId());
    }

    @Test
    @DisplayName("HU89 CA8 / HU111 - la base rechaza dos copias vivas de la misma version en el mismo curso")
    void theDatabaseRejectsTwoLiveCopiesOfTheSameVersion() throws SQLException {
        final ItemResponseDto shared = items.createItem(TestOrganizations.PRIMARY, question("Publicada"), AUTHOR, COURSE);
        insertMarketplaceCopy(shared, COURSE);

        final SQLException rejected = assertThrows(SQLException.class, () -> insertMarketplaceCopy(shared, COURSE));

        assertEquals(UNIQUE_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("ux_items_course_marketplace_source"), rejected.getMessage());
    }

    @Test
    @DisplayName("HU111 - la copia es del curso: la base rechaza la de otro docente del mismo curso")
    void theDatabaseRejectsACopyByAnotherTeacherOfTheCourse() throws SQLException {
        final ItemResponseDto shared = items.createItem(TestOrganizations.PRIMARY, question("Publicada"), AUTHOR, COURSE);
        insertMarketplaceCopy(shared, COURSE);

        final SQLException rejected = assertThrows(SQLException.class,
                () -> insertMarketplaceCopy(shared, COURSE, "otro-docente-del-curso"));

        assertEquals(UNIQUE_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("ux_items_course_marketplace_source"), rejected.getMessage());
    }

    @Test
    @DisplayName("HU111 - la misma version del catalogo se puede copiar una vez en cada curso del profesor")
    void theSameVersionCanBeCopiedOncePerCourse() throws SQLException {
        final ItemResponseDto shared = items.createItem(TestOrganizations.PRIMARY, question("Publicada"), AUTHOR, COURSE);
        insertMarketplaceCopy(shared, COURSE);

        insertMarketplaceCopy(shared, UUID.fromString("00000000-0000-0000-0000-000000000222"));

        assertEquals(2, count("SELECT count(*) FROM teoricos.items WHERE marketplace_source_item_id = "
                + shared.getItemId() + " AND author_id = ?::text", TARGET));
    }

    @Test
    @DisplayName("HU89 - la base rechaza una publicacion incompleta y la publicacion de una copia de contenido")
    void theDatabaseRejectsInvalidPublications() throws Exception {
        final ItemResponseDto bank = items.createItem(TestOrganizations.PRIMARY, question("Del banco"), AUTHOR, COURSE);
        final UUID source = composedChallenge(bank.getItemVersionId());
        final long copy = jdbc.queryForObject("SELECT v.item_id FROM teoricos.content_items ci "
                + "JOIN teoricos.item_versions v ON v.id = ci.item_version_id JOIN teoricos.contents c "
                + "ON c.id = ci.content_id WHERE c.challenge_id = ?", Long.class, source);

        final SQLException incomplete = assertThrows(SQLException.class, () -> execute(
                "UPDATE teoricos.items SET sharing_id = gen_random_uuid() WHERE id = " + bank.getItemId()));
        final SQLException contentCopy = assertThrows(SQLException.class, () -> execute(
                "UPDATE teoricos.items SET sharing_id = gen_random_uuid(), shared_at = now() WHERE id = " + copy));

        assertEquals(CHECK_VIOLATION, incomplete.getSQLState(), incomplete.getMessage());
        assertTrue(incomplete.getMessage().contains("ck_items_sharing_complete"), incomplete.getMessage());
        assertEquals(CHECK_VIOLATION, contentCopy.getSQLState(), contentCopy.getMessage());
        assertTrue(contentCopy.getMessage().contains("ck_items_sharing_bank_only"), contentCopy.getMessage());
    }

    private UUID composedChallenge() {
        return composedChallenge(items.createItem(TestOrganizations.PRIMARY, question("Que politica sigue una pila?"), AUTHOR, COURSE).getItemVersionId());
    }

    private UUID composedChallenge(final Long versionId) {
        final UUID challenge = challenge();
        composer.compose(TestOrganizations.PRIMARY, AUTHOR, new ComposeContentRequest(challenge,
                List.of(new ContentItemRequest(versionId, 1, new BigDecimal("100.00")))));
        return challenge;
    }

    private UUID challenge() {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        return challenge;
    }

    private static ItemRequestDto question(final String statement) {
        return ItemRequestDto.builder()
                .statement(statement)
                .type(ItemType.TRUE_FALSE)
                .payload(JsonNodeFactory.instance.objectNode())
                .criterion(JsonNodeFactory.instance.objectNode().put("correct_value", true))
                .build();
    }

    private void insertMarketplaceCopy(final ItemResponseDto source, final UUID course) throws SQLException {
        insertMarketplaceCopy(source, course, TARGET.toString());
    }

    private void insertMarketplaceCopy(final ItemResponseDto source, final UUID course, final String author)
            throws SQLException {
        execute("INSERT INTO teoricos.items (organization_id, author_id, created_at, marketplace_source_item_id, "
                + "marketplace_source_version_id, course_cohort_id) VALUES ('" + TestOrganizations.PRIMARY + "', '" + author + "', now(), "
                + source.getItemId() + ", " + source.getItemVersionId() + ", '" + course + "')");
    }

    private static void execute(final String sql) throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute(sql);
        }
    }

    private int count(final String sql, final UUID id) {
        final Integer rows = jdbc.queryForObject(sql, Integer.class, id);
        return rows == null ? 0 : rows;
    }
}
