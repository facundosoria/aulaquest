package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;

import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.AiUnavailableReason;
import ar.edu.utn.frc.tup.p4.models.ReanalysisStatus;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU91 (#8456) - La sugerencia del Tema 07 en la base: el estado sale de la tabla de referencia,
 * los datos de la sugerencia van todos juntos y solo con {@code SUGGESTED}, el historial guarda la
 * sugerencia original completa o nada, y la cohorte del generador solo va con un origen.
 *
 * <p><strong>Necesita Docker.</strong> Corre las migraciones reales sobre PostgreSQL y escribe con
 * el usuario de aplicacion, como produccion. Sin Docker JUnit lo saltea, y saltado quiere decir que
 * las restricciones no se verificaron en esa corrida.</p>
 */
@EnabledIfDockerAvailable
class CorrectionSuggestionMigrationPostgresTest {

    /** check_violation. Se compara el codigo y no el texto, que cambia con el idioma del servidor. */
    private static final String CHECK_VIOLATION = "23514";

    /** foreign_key_violation. */
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private static final String AUTHOR = "prof-hu91-migration";

    private static final String SET_SUGGESTED = "UPDATE teoricos.manual_correction SET "
            + "suggestion_status = 'SUGGESTED', suggestion_requested_at = now(), suggestion_correct = true, "
            + "suggestion_reason = ?, suggestion_source = 'LLM_SERVICE', suggestion_suspect = false, "
            + "suggestion_detail = '{\"matched_terms\": [\"pila\"]}'::jsonb, suggested_at = now() WHERE id = ?";

    private final UUID content = UUID.randomUUID();
    private final UUID evaluation = UUID.randomUUID();
    private final UUID correction = UUID.randomUUID();

    @BeforeAll
    static void migrate() {
        MigratedPostgres.start();
    }

    @BeforeEach
    void aPendingAnswer() throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner()) {
            try (PreparedStatement insert = owner.prepareStatement("INSERT INTO teoricos.contents "
                    + "(organization_id, id, author_id, total_points, correction, created_at) VALUES ('" + TestOrganizations.PRIMARY + "', ?, ?, 100.00, 'DEFERRED', now())")) {
                insert.setObject(1, content);
                insert.setString(2, AUTHOR);
                insert.executeUpdate();
            }
            final long item = generatedId(owner,
                    "INSERT INTO teoricos.items (organization_id, author_id) VALUES ('" + TestOrganizations.PRIMARY + "', '" + AUTHOR + "') RETURNING id");
            final long version = generatedId(owner, "INSERT INTO teoricos.item_versions "
                    + "(item_id, version_number, statement, type, payload, criterion) VALUES (" + item
                    + ", 1, 'Explique que es una pila', 'OPEN_ANSWER', '{}', '{}') RETURNING id");
            final long contentItem = generatedId(owner, "INSERT INTO teoricos.content_items "
                    + "(content_id, item_version_id, item_order, points) VALUES ('" + content + "', " + version
                    + ", 1, 100.00) RETURNING id");
            try (PreparedStatement insert = owner.prepareStatement("INSERT INTO teoricos.evaluation "
                    + "(id, delivery_id, content_id, status, correction) VALUES (?, ?, ?, ?, 'DEFERRED')")) {
                insert.setObject(1, evaluation);
                insert.setObject(2, UUID.randomUUID());
                insert.setObject(3, content);
                insert.setString(4, EvaluationStatus.PENDING);
                insert.executeUpdate();
            }
            final long evaluationItem = generatedId(owner, "INSERT INTO teoricos.evaluation_item "
                    + "(evaluation_id, content_item_id, points_assigned, status) VALUES ('" + evaluation + "', "
                    + contentItem + ", 100.00, '" + EvaluationStatus.PENDING + "') RETURNING id");
            try (PreparedStatement insert = owner.prepareStatement("INSERT INTO teoricos.manual_correction "
                    + "(id, evaluation_item_id, created_at) VALUES (?, ?, now())")) {
                insert.setObject(1, correction);
                insert.setLong(2, evaluationItem);
                insert.executeUpdate();
            }
        }
    }

    @AfterEach
    void cleanUp() throws SQLException {
        // El usuario de aplicacion no puede borrar (HU20): limpia el dueno, de las hojas a la raiz.
        try (Connection owner = MigratedPostgres.asOwner()) {
            update(owner, "DELETE FROM teoricos.correction_history WHERE manual_correction_id = ?", correction);
            update(owner, "DELETE FROM teoricos.manual_correction WHERE id = ?", correction);
            update(owner, "DELETE FROM teoricos.evaluation_item WHERE evaluation_id = ?", evaluation);
            update(owner, "DELETE FROM teoricos.evaluation WHERE id = ?", evaluation);
            update(owner, "DELETE FROM teoricos.content_items WHERE content_id = ?", content);
            update(owner, "DELETE FROM teoricos.contents WHERE id = ?", content);
            update(owner, "DELETE FROM teoricos.item_versions WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE author_id = ?)", AUTHOR);
            update(owner, "DELETE FROM teoricos.items WHERE author_id = ?", AUTHOR);
        }
    }

    /**
     * Compara contra el enum y no contra una lista escrita a mano: si alguien suma un estado a
     * {@link SuggestionStatus} y se olvida del {@code INSERT}, falla aca y no en produccion.
     */
    @Test
    @DisplayName("HU91 #8456: suggestion_statuses tiene exactamente los valores de SuggestionStatus")
    void suggestionStatusesHasExactlyTheValuesOfTheEnum() throws SQLException {
        final Set<String> expected = Arrays.stream(SuggestionStatus.values()).map(Enum::name)
                .collect(Collectors.toSet());

        final Set<String> found = new HashSet<>();
        try (Connection app = MigratedPostgres.asAppUser();
             Statement select = app.createStatement();
             ResultSet rows = select.executeQuery("SELECT code FROM teoricos.suggestion_statuses")) {
            while (rows.next()) {
                found.add(rows.getString(1));
            }
        }

        assertEquals(expected, found);
    }

    @Test
    @DisplayName("HU91-CA1 #8456: la app guarda una sugerencia completa con su motivo y su origen")
    void theAppStoresACompleteSuggestion() throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement update = app.prepareStatement(SET_SUGGESTED)) {
            update.setString(1, "FULL_COVERAGE");
            update.setObject(2, correction);
            assertEquals(1, update.executeUpdate());
        }
    }

    @Test
    @DisplayName("HU91 #8456: un motivo desconocido del Tema 07 se guarda tal como llega")
    void anUnknownReasonIsStoredAsItArrives() throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser();
             PreparedStatement update = app.prepareStatement(SET_SUGGESTED)) {
            update.setString(1, "SOME_FUTURE_REASON");
            update.setObject(2, correction);
            assertEquals(1, update.executeUpdate());
        }
    }

    @Test
    @DisplayName("HU91 #8456: SUGGESTED sin motivo viola ck_manual_correction_suggestion")
    void aSuggestionWithoutReasonIsRejected() {
        assertCheck("ck_manual_correction_suggestion", "UPDATE teoricos.manual_correction SET "
                + "suggestion_status = 'SUGGESTED', suggestion_requested_at = now(), suggestion_correct = true, "
                + "suggestion_source = 'LLM_SERVICE', suggestion_suspect = false, suggested_at = now() WHERE id = ?");
    }

    @Test
    @DisplayName("HU91-CA3 #8456: una respuesta sin sugerencia no puede guardar datos de sugerencia")
    void aPendingRequestCannotCarrySuggestionData() {
        assertCheck("ck_manual_correction_suggestion", "UPDATE teoricos.manual_correction SET "
                + "suggestion_status = 'UNAVAILABLE', suggestion_requested_at = now(), suggestion_correct = false "
                + "WHERE id = ?");
    }

    @Test
    @DisplayName("HU91 respaldo lexico: REQUESTED admite el resultado sin IA completo, sin origen ni hora de sugerencia")
    void aRequestedAnswerCanKeepTheLexicalFallback() throws SQLException {
        assertEquals(1, asAppUser("UPDATE teoricos.manual_correction SET suggestion_status = 'REQUESTED', "
                + "suggestion_requested_at = now(), suggestion_correct = true, suggestion_reason = 'FULL_COVERAGE', "
                + "suggestion_suspect = false, suggestion_detail = '{\"ai_outcome\":\"UNAVAILABLE\"}'::jsonb "
                + "WHERE id = ?", correction));
    }

    @Test
    @DisplayName("HU91 respaldo lexico: un respaldo en REQUESTED no puede llevar suggestion_source ni suggested_at")
    void aRequestedFallbackCannotLookLikeASuggestion() {
        final String fallback = "UPDATE teoricos.manual_correction SET suggestion_status = 'REQUESTED', "
                + "suggestion_requested_at = now(), suggestion_correct = true, suggestion_reason = 'FULL_COVERAGE', "
                + "suggestion_suspect = false, suggestion_detail = '{}'::jsonb, ";
        assertCheck("ck_manual_correction_suggestion", fallback + "suggestion_source = 'LLM_SERVICE' WHERE id = ?");
        assertCheck("ck_manual_correction_suggestion", fallback + "suggested_at = now() WHERE id = ?");
    }

    @Test
    @DisplayName("HU91 respaldo lexico: un respaldo a medias en REQUESTED viola ck_manual_correction_suggestion")
    void aPartialFallbackIsRejected() {
        assertCheck("ck_manual_correction_suggestion", "UPDATE teoricos.manual_correction SET "
                + "suggestion_status = 'REQUESTED', suggestion_requested_at = now(), suggestion_correct = true "
                + "WHERE id = ?");
    }

    @Test
    @DisplayName("HU91 #8456: un estado con pedido exige la hora del pedido")
    void aStatusWithoutRequestTimeIsRejected() {
        assertCheck("ck_manual_correction_suggestion_requested",
                "UPDATE teoricos.manual_correction SET suggestion_status = 'REQUESTED' WHERE id = ?");
    }

    @Test
    @DisplayName("HU91 #8456: un estado fuera de suggestion_statuses viola la foreign key")
    void anUnknownStatusIsRejected() {
        final SQLException rejected = assertThrows(SQLException.class, () -> asAppUser(
                "UPDATE teoricos.manual_correction SET suggestion_status = 'ACCEPTED', "
                        + "suggestion_requested_at = now() WHERE id = ?", correction));

        assertEquals(FOREIGN_KEY_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("fk_manual_correction_suggestion_status"), rejected.getMessage());
    }

    @Test
    @DisplayName("Re-analisis: reanalysis_statuses tiene exactamente los valores de ReanalysisStatus")
    void reanalysisStatusesHasExactlyTheValuesOfTheEnum() throws SQLException {
        final Set<String> expected = Arrays.stream(ReanalysisStatus.values()).map(Enum::name)
                .collect(Collectors.toSet());

        final Set<String> found = new HashSet<>();
        try (Connection app = MigratedPostgres.asAppUser();
             Statement select = app.createStatement();
             ResultSet rows = select.executeQuery("SELECT code FROM teoricos.reanalysis_statuses")) {
            while (rows.next()) {
                found.add(rows.getString(1));
            }
        }
        assertEquals(expected, found);
    }

    @Test
    @DisplayName("Avisos de IA: ai_unavailable_reasons tiene exactamente los valores de AiUnavailableReason")
    void aiUnavailableReasonsHasExactlyTheValuesOfTheEnum() throws SQLException {
        final Set<String> expected = Arrays.stream(AiUnavailableReason.values()).map(Enum::name)
                .collect(Collectors.toSet());

        final Set<String> found = new HashSet<>();
        try (Connection app = MigratedPostgres.asAppUser();
             Statement select = app.createStatement();
             ResultSet rows = select.executeQuery("SELECT code FROM teoricos.ai_unavailable_reasons")) {
            while (rows.next()) {
                found.add(rows.getString(1));
            }
        }
        assertEquals(expected, found);
    }

    @Test
    @DisplayName("Avisos de IA: la app guarda una respuesta sin sugerencia con su motivo")
    void theAppStoresAnUnavailableReason() throws SQLException {
        assertEquals(1, asAppUser("UPDATE teoricos.manual_correction SET suggestion_status = 'UNAVAILABLE', "
                + "suggestion_requested_at = now(), suggestion_unavailable_reason = 'TEACHER_KEY_NO_BALANCE' "
                + "WHERE id = ?", correction));
    }

    @Test
    @DisplayName("Avisos de IA: un motivo fuera de ai_unavailable_reasons viola la foreign key")
    void anUnknownUnavailableReasonIsRejected() {
        final SQLException rejected = assertThrows(SQLException.class, () -> asAppUser(
                "UPDATE teoricos.manual_correction SET suggestion_unavailable_reason = 'KEY_NO_BALANCE' WHERE id = ?",
                correction));

        assertEquals(FOREIGN_KEY_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("fk_manual_correction_suggestion_unavailable_reason"),
                rejected.getMessage());
    }

    @Test
    @DisplayName("Re-analisis: la app guarda un re-analisis en curso con su contexto")
    void theAppStoresAReanalysis() throws SQLException {
        assertEquals(1, asAppUser("UPDATE teoricos.manual_correction SET reanalysis_status = 'REQUESTED', "
                + "reanalysis_count = 1, reanalysis_sequence = 1, reanalysis_requested_at = now(), "
                + "reanalysis_requested_by = '"
                + AUTHOR
                + "', reanalysis_context = 'Solo dos ejemplos' WHERE id = ?", correction));
    }

    @Test
    @DisplayName("Re-analisis: REQUESTED sin hora de pedido, cuenta negativa o contexto vacio o largo violan sus CHECK")
    void anInvalidReanalysisIsRejected() {
        assertCheck("ck_manual_correction_reanalysis_requested",
                "UPDATE teoricos.manual_correction SET reanalysis_status = 'REQUESTED' WHERE id = ?");
        assertCheck("ck_manual_correction_reanalysis_count",
                "UPDATE teoricos.manual_correction SET reanalysis_count = -1 WHERE id = ?");
        assertCheck("ck_manual_correction_reanalysis_context",
                "UPDATE teoricos.manual_correction SET reanalysis_context = '' WHERE id = ?");
        assertCheck("ck_manual_correction_reanalysis_context",
                "UPDATE teoricos.manual_correction SET reanalysis_context = repeat('a', 1001) WHERE id = ?");
    }

    @Test
    @DisplayName("Contrato 2026-11-10: la secuencia de la clave nunca queda por debajo de lo descontado del tope")
    void theKeySequenceNeverFallsBelowTheCount() throws SQLException {
        assertCheck("ck_manual_correction_reanalysis_sequence",
                "UPDATE teoricos.manual_correction SET reanalysis_count = 2, reanalysis_sequence = 1 WHERE id = ?");
        assertEquals(1, asAppUser("UPDATE teoricos.manual_correction SET reanalysis_count = 1, "
                + "reanalysis_sequence = 3 WHERE id = ?", correction));
    }

    @Test
    @DisplayName("Re-analisis: un estado fuera de reanalysis_statuses viola la foreign key")
    void anUnknownReanalysisStatusIsRejected() {
        final SQLException rejected = assertThrows(SQLException.class, () -> asAppUser(
                "UPDATE teoricos.manual_correction SET reanalysis_status = 'SUGGESTED', "
                        + "reanalysis_requested_at = now() WHERE id = ?", correction));

        assertEquals(FOREIGN_KEY_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains("fk_manual_correction_reanalysis_status"), rejected.getMessage());
    }

    @Test
    @DisplayName("HU91-CA2 #8456: el historial guarda la sugerencia original junto a la decision del profesor")
    void theHistoryKeepsTheOriginalSuggestion() throws SQLException {
        assertEquals(1, asAppUser("INSERT INTO teoricos.correction_history (manual_correction_id, teacher_id, "
                + "new_points, suggestion_correct, suggestion_reason, suggested_points) "
                + "VALUES (?, '" + AUTHOR + "', 40.00, true, 'FULL_COVERAGE', 100.00)", correction));
    }

    @Test
    @DisplayName("HU91-CA2 #8456: una sugerencia original a medias viola ck_correction_history_suggestion")
    void aPartialSuggestionInTheHistoryIsRejected() {
        assertCheck("ck_correction_history_suggestion", "INSERT INTO teoricos.correction_history "
                + "(manual_correction_id, teacher_id, new_points, suggestion_correct) VALUES (?, '" + AUTHOR
                + "', 40.00, true)");
    }

    @Test
    @DisplayName("HU91 D1 #8456: una cohorte sin origen viola ck_items_origin_cohort")
    void aCohortWithoutOriginIsRejected() {
        assertCheck("ck_items_origin_cohort", "INSERT INTO teoricos.items (organization_id, author_id, origin_course_cohort_id) "
                + "VALUES ('" + TestOrganizations.PRIMARY + "', '" + AUTHOR + "', ?)", UUID.randomUUID());
    }

    @Test
    @DisplayName("HU91 D1 #8456: un item importado guarda su cohorte junto al origen")
    void anImportedItemKeepsItsCohort() throws SQLException {
        assertEquals(1, asAppUser("INSERT INTO teoricos.items (organization_id, author_id, origin_generation_request_id, "
                + "origin_position, origin_course_cohort_id, origin_source) "
                + "VALUES ('" + TestOrganizations.PRIMARY + "', '" + AUTHOR + "', gen_random_uuid(), 1, ?, 'GENERATOR')",
                UUID.randomUUID()));
    }

    private void assertCheck(final String constraint, final String sql) {
        assertCheck(constraint, sql, correction);
    }

    private static void assertCheck(final String constraint, final String sql, final Object parameter) {
        final SQLException rejected = assertThrows(SQLException.class, () -> asAppUser(sql, parameter));

        assertEquals(CHECK_VIOLATION, rejected.getSQLState(), rejected.getMessage());
        assertTrue(rejected.getMessage().contains(constraint), rejected.getMessage());
    }

    private static int asAppUser(final String sql, final Object parameter) throws SQLException {
        try (Connection app = MigratedPostgres.asAppUser()) {
            return update(app, sql, parameter);
        }
    }

    private static int update(final Connection connection, final String sql, final Object parameter)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, parameter);
            return statement.executeUpdate();
        }
    }

    private static long generatedId(final Connection connection, final String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet row = statement.executeQuery(sql)) {
            assertTrue(row.next());
            return row.getLong(1);
        }
    }
}
