package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemImportService.ItemImport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * HU84 - El origen de un item importado contra PostgreSQL de verdad.
 *
 * <p><strong>Necesita Docker.</strong> Lo que se prueba depende de PostgreSQL: el indice unico
 * parcial {@code ux_items_author_origin}, que H2 no tiene, y los CHECK de la migracion. Sin Docker
 * JUnit lo saltea, y saltado quiere decir que la concurrencia no se verifico en esa corrida.</p>
 *
 * <p>Como el test de carrera de la HU82, usa un pool chico y cierra su contexto al terminar: el
 * PostgreSQL de los tests es uno solo y cada contexto de Spring abierto le ocupa conexiones.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ItemImportPostgresTest {

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    private static final String TEACHER = "teacher-hu84-pg";

    /** HU108: otro profesor, cuyos origin no cuentan como importados por {@link #TEACHER}. */
    private static final String OTHER_TEACHER = "teacher-hu108-pg-other";

    /** El unico puntaje de un cuestionario de una pregunta (CI-69). */
    private static final BigDecimal FULL_SCORE = new BigDecimal("100.00");

    /** Cuantas importaciones de la misma pregunta se largan juntas. */
    private static final int IMPORTS = 4;

    /** Cuanto se espera, como mucho, a que terminen. */
    private static final long TIMEOUT_SECONDS = 30;

    /** unique_violation y check_violation: se compara el codigo, no el texto. */
    private static final String UNIQUE_VIOLATION = "23505";
    private static final String CHECK_VIOLATION = "23514";

    @Autowired
    private ItemImportService imports;
    @Autowired
    private ItemService items;
    @Autowired
    private ContentComposer composer;
    @Autowired
    private JdbcTemplate jdbc;

    private final UUID request = UUID.randomUUID();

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
        // Una conexion por importacion simultanea, y ninguna de mas mientras el contexto vive.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> String.valueOf(IMPORTS));
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }

    @AfterEach
    void cleanUp() throws SQLException {
        // El usuario de aplicacion no puede borrar (HU20): limpia el dueno.
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.content_items WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE author_id = '" + TEACHER + "')");
            statement.execute("DELETE FROM teoricos.contents WHERE author_id = '" + TEACHER + "'");
            statement.execute("DELETE FROM teoricos.item_audit WHERE author_id = '" + TEACHER + "'");
            // Las copias de HU50 apuntan a la version del item importado: se borran antes.
            for (final String items : new String[] {"source_item_id IS NOT NULL", "source_item_id IS NULL"}) {
                statement.execute("DELETE FROM teoricos.item_versions WHERE item_id IN "
                        + "(SELECT id FROM teoricos.items WHERE author_id = '" + TEACHER + "' AND " + items + ")");
                statement.execute("DELETE FROM teoricos.items WHERE author_id = '" + TEACHER + "' AND " + items);
            }
            statement.execute("DELETE FROM teoricos.items WHERE author_id = '" + OTHER_TEACHER + "'");
        }
    }

    @Test
    @DisplayName("HU84 CA4 - dos importaciones simultaneas del mismo origin dejan un solo item y las dos lo devuelven")
    void simultaneousImportsLeaveASingleItem() throws Exception {
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(IMPORTS);
        try {
            final Callable<ItemImport> importOnce = () -> {
                start.await();
                return imports.importItem(TestOrganizations.PRIMARY, question(3), TEACHER, COURSE);
            };
            final List<Future<ItemImport>> results = new ArrayList<>();
            for (int i = 0; i < IMPORTS; i++) {
                results.add(pool.submit(importOnce));
            }
            // Todas esperan en el latch: se largan juntas para que pasen la busqueda antes del alta.
            start.countDown();

            final List<ItemImport> done = results.stream().map(ItemImportPostgresTest::resultOf).toList();
            assertThat(done).filteredOn(ItemImport::created).hasSize(1);
            assertThat(done).extracting(result -> result.item().getItemId()).containsOnly(
                    done.getFirst().item().getItemId());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, importedRows(3));
    }

    @Test
    @DisplayName("HU84 CA5 - el indice deja volver a importar una pregunta borrada")
    void theIndexAllowsImportingADeletedItemAgain() {
        final ItemImport first = imports.importItem(TestOrganizations.PRIMARY, question(3), TEACHER, COURSE);
        items.deleteItem(TestOrganizations.PRIMARY, first.item().getItemId(), TEACHER);

        final ItemImport again = imports.importItem(TestOrganizations.PRIMARY, question(3), TEACHER, COURSE);

        assertTrue(again.created());
        assertThat(again.item().getItemId()).isNotEqualTo(first.item().getItemId());
    }

    @Test
    @DisplayName("HU84 - la base rechaza dos items vivos del mismo profesor con el mismo origen")
    void theDatabaseRejectsTwoLiveItemsWithTheSameOrigin() throws SQLException {
        insertItem(request, 3);

        final SQLException rejected = assertThrows(SQLException.class, () -> insertItem(request, 3));

        assertEquals(UNIQUE_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("ux_items_author_origin"), rejected.getMessage());
    }

    @Test
    @DisplayName("HU84 CA6 - la base rechaza un origen incompleto")
    void theDatabaseRejectsAnIncompleteOrigin() {
        final SQLException rejected = assertThrows(SQLException.class, () -> insertItem(request, null));

        assertEquals(CHECK_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("ck_items_origin_complete"), rejected.getMessage());
    }

    @Test
    @DisplayName("HU84 CA6 - la base rechaza una posicion menor que 1")
    void theDatabaseRejectsAPositionBelowOne() {
        final SQLException rejected = assertThrows(SQLException.class, () -> insertItem(request, 0));

        assertEquals(CHECK_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("ck_items_origin_position"), rejected.getMessage());
    }

    @Test
    @DisplayName("HU84 + HU50 (CI-72) - componer con una pregunta importada copia el item sin su origen y no choca con el indice")
    void composingWithAnImportedQuestionCopiesItWithoutTheOrigin() {
        final ItemImport imported = imports.importItem(TestOrganizations.PRIMARY, question(3), TEACHER, COURSE);
        final Long versionId = imported.item().getItemVersionId();

        // Dos cuestionarios con la misma pregunta: si la copia heredara el origen, la segunda
        // composicion (o la primera, frente al item importado) chocaria con ux_items_author_origin.
        for (int i = 0; i < 2; i++) {
            composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(UUID.randomUUID(),
                    List.of(new ContentItemRequest(versionId, 1, FULL_SCORE))));
        }

        final List<Map<String, Object>> copies = jdbc.queryForList("SELECT origin_generation_request_id, "
                + "origin_position FROM teoricos.items WHERE author_id = ? AND source_item_id = ?",
                TEACHER, imported.item().getItemId());
        assertThat(copies).hasSize(2).allSatisfy(copy -> {
            assertThat(copy.get("origin_generation_request_id")).isNull();
            assertThat(copy.get("origin_position")).isNull();
        });
        assertEquals(1, importedRows(3));
    }

    @Test
    @DisplayName("HU108 (#8213) - importedOrigins devuelve solo los origin vivos del profesor en esa posicion")
    void importedOriginsReturnsOnlyTheLiveOriginsOfTheTeacherAtThatPosition() throws SQLException {
        final UUID live = UUID.randomUUID();
        final UUID deleted = UUID.randomUUID();
        final UUID otherTeacher = UUID.randomUUID();
        final UUID otherPosition = UUID.randomUUID();
        final UUID unknown = UUID.randomUUID();
        insertItem(TEACHER, live, 1, false);
        insertItem(TEACHER, deleted, 1, true);
        insertItem(OTHER_TEACHER, otherTeacher, 1, false);
        insertItem(TEACHER, otherPosition, 2, false);

        final Set<UUID> known = imports.importedOrigins(TestOrganizations.PRIMARY, List.of(live, deleted, otherTeacher, otherPosition, unknown)
                .stream().map(id -> new ItemOriginDto(id, 1, COURSE)).toList(), TEACHER);

        assertThat(known).containsExactly(live);
    }

    @Test
    @DisplayName("HU108 (#8213) - importedOrigins de un lote vacio no consulta, y rechaza un lote con dos posiciones")
    void importedOriginsOfAnEmptyBatchIsEmptyAndTwoPositionsAreRejected() {
        assertThat(imports.importedOrigins(TestOrganizations.PRIMARY, List.of(), TEACHER)).isEmpty();

        assertThrows(IllegalArgumentException.class, () -> imports.importedOrigins(TestOrganizations.PRIMARY, List.of(
                new ItemOriginDto(UUID.randomUUID(), 1, COURSE), new ItemOriginDto(UUID.randomUUID(), 2, COURSE)), TEACHER));
    }

    @Test
    @DisplayName("HU108 (#8213) - importNew crea la pregunta sin buscarla antes")
    void importNewCreatesTheQuestion() {
        final ItemImport created = imports.importNew(TestOrganizations.PRIMARY, question(3), TEACHER, COURSE);

        assertTrue(created.created());
        assertEquals(1, importedRows(3));
    }

    @Test
    @DisplayName("HU108 (#8213) - si la pregunta ya estaba, importNew choca con el indice y devuelve la que gano")
    void importNewReturnsTheWinnerWhenTheQuestionWasAlreadyImported() {
        final ItemImport first = imports.importItem(TestOrganizations.PRIMARY, question(3), TEACHER, COURSE);

        final ItemImport again = imports.importNew(TestOrganizations.PRIMARY, question(3), TEACHER, COURSE);

        assertThat(again.created()).isFalse();
        assertThat(again.item().getItemId()).isEqualTo(first.item().getItemId());
        assertEquals(1, importedRows(3));
    }

    @Test
    @DisplayName("HU108 (#8213) - importAllNew crea el lote entero, en el orden del pedido")
    void importAllNewCreatesTheWholeBatchInOrder() {
        final List<ItemImport> created = imports.importAllNew(TestOrganizations.PRIMARY, List.of(question(3), question(4), question(5)),
                TEACHER, COURSE);

        assertThat(created).hasSize(3).allMatch(ItemImport::created);
        assertThat(created).extracting(result -> result.item().getItemId()).doesNotHaveDuplicates();
        for (int position = 3; position <= 5; position++) {
            assertEquals(1, importedRows(position));
        }
    }

    @Test
    @DisplayName("HU108 (#8213) - si una pregunta del lote choca con el indice, importAllNew no deja ninguna del lote")
    void importAllNewLeavesNothingWhenOneQuestionCollides() {
        imports.importItem(TestOrganizations.PRIMARY, question(5), TEACHER, COURSE);

        assertThrows(DataAccessException.class, () -> imports.importAllNew(TestOrganizations.PRIMARY,
                List.of(question(3), question(4), question(5)), TEACHER, COURSE));

        assertEquals(0, importedRows(3));
        assertEquals(0, importedRows(4));
        assertEquals(1, importedRows(5));
    }

    private ItemRequestDto question(final int position) {
        return ItemRequestDto.builder()
                .statement("Que politica sigue una pila?")
                .type(ItemType.TRUE_FALSE)
                .payload(JsonNodeFactory.instance.objectNode())
                .criterion(JsonNodeFactory.instance.objectNode().put("correct_value", true))
                .origin(new ItemOriginDto(request, position, COURSE))
                .build();
    }

    private int importedRows(final int position) {
        final Integer rows = jdbc.queryForObject("SELECT count(*) FROM teoricos.items WHERE author_id = ? "
                + "AND origin_generation_request_id = ? AND origin_position = ?", Integer.class,
                TEACHER, request, position);
        return rows == null ? 0 : rows;
    }

    private void insertItem(final UUID generationRequestId, final Integer position) throws SQLException {
        insertItem(TEACHER, generationRequestId, position, false);
    }

    private void insertItem(final String authorId, final UUID generationRequestId, final Integer position,
                            final boolean deleted) throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner();
             PreparedStatement insert = owner.prepareStatement("INSERT INTO teoricos.items "
                     + "(organization_id, author_id, created_at, origin_generation_request_id, origin_position, origin_source, "
                     + "deleted_at) VALUES ('" + TestOrganizations.PRIMARY + "', ?, now(), ?, ?, 'GENERATOR', CASE WHEN CAST(? AS boolean) THEN now() END)")) {
            insert.setString(1, authorId);
            insert.setObject(2, generationRequestId);
            insert.setObject(3, position);
            insert.setBoolean(4, deleted);
            insert.executeUpdate();
        }
    }

    private static ItemImport resultOf(final Future<ItemImport> future) {
        try {
            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new AssertionError("una importacion fallo en lugar de devolver el item", failure);
        }
    }
}
