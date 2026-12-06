package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunResponse;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.AcademicRecordAnonymizer;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU19 de punta a punta sobre H2, con el servicio real y entregas corregidas por el servicio real.
 *
 * <p>Cubre los escenarios 1 y 3 de la HU, la regla de D11 (un codigo aleatorio por alumno, sin hash y
 * sin tocar {@code updated_at}), la de D13 (plazo y intentos en curso) y la re-ejecucion. Lo que solo
 * se puede probar contra PostgreSQL (que el id original no quede en ninguna columna de ninguna tabla,
 * los CHECK de la migracion y la concurrencia) esta en {@code AcademicRecordAnonymizationPostgresTest}.</p>
 */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class AcademicRecordAnonymizationIntegrationTest {

    private static final String ADMIN = "admin-hu19";

    /** Mas que el plazo de retencion por defecto: la actividad ya no bloquea. */
    private static final int EXPIRED_YEARS = 6;

    /** Menos que el plazo de retencion por defecto: la actividad todavia bloquea. */
    private static final int RECENT_YEARS = 1;

    /** El plazo de retencion por defecto, el de {@code app.retention.anonymization-years}. */
    private static final int RETENTION_YEARS = 5;

    @Autowired private AcademicRecordAnonymizer anonymizer;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationService evaluations;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;
    @Autowired private TransactionTemplate transactions;

    private AnonymizationFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new AnonymizationFixture(items, contents, drafts, evaluations, jdbc, clock);
        fixture.cleanup();
    }

    @AfterEach
    void tearDown() {
        fixture.cleanup();
    }

    // ---------- Escenario 1 / CA1 / CA2 ----------

    @Test
    @DisplayName("HU19 Escenario 1 / CA1 / CA2 - tres correcciones conservan nota, estado y contenido; el alumno pasa a "
            + "ser un codigo nuevo")
    void threeCorrectionsKeepGradeStatusAndContent() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final List<UUID> attempts = List.of(
                fixture.submitted(quiz, "alumna-ana", true, true),
                fixture.submitted(quiz, "alumna-ana", true, false),
                fixture.submitted(quiz, "alumna-ana", false, false));
        attempts.forEach(attempt -> fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS)));
        final List<Map<String, Object>> before = academicRecord(attempts);

        final AnonymizationRunResponse summary = anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));

        assertThat(academicRecord(attempts)).isEqualTo(before);
        assertThat(attempts).extracting(fixture::studentOf).doesNotContain("alumna-ana");
        assertThat(summary.anonymizedStudents()).isEqualTo(1);
        assertThat(summary.anonymizedAttempts()).isEqualTo(3);
    }

    @Test
    @DisplayName("HU19 Escenario 1 / CA2 - el detalle por pregunta de cada correccion queda igual")
    void thePerQuestionDetailIsUnchanged() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-ana", true, false);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        final List<Map<String, Object>> before = perQuestion(attempt);

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));

        assertThat(perQuestion(attempt)).isEqualTo(before);
        assertThat(before).extracting(row -> (BigDecimal) row.get("POINTS_OBTAINED"))
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("50.00"), BigDecimal.ZERO);
    }

    // ---------- Escenario 3 / CA2 ----------

    @Test
    @DisplayName("HU19 Escenario 3 / CA2 - el promedio del cuestionario, recalculado despues, da exactamente igual")
    void theAverageOfTheQuizIsExactlyTheSame() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final List<UUID> attempts = List.of(
                fixture.submitted(quiz, "alumno-1", true, true),
                fixture.submitted(quiz, "alumno-2", true, false),
                fixture.submitted(quiz, "alumno-3", false, false),
                fixture.submitted(quiz, "alumno-4", true, true),
                fixture.submitted(quiz, "alumno-5", false, true));
        attempts.forEach(attempt -> fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS)));
        final BigDecimal before = average(quiz);

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumno-1", "alumno-3", "alumno-5"));

        assertThat(average(quiz)).isEqualByComparingTo(before);
        assertThat(before).isEqualByComparingTo("60.00");
    }

    // ---------- D11 ----------

    @Test
    @DisplayName("HU19 / D11 - todos los intentos de un alumno reciben el mismo codigo; dos alumnos, codigos distintos")
    void oneCodePerStudentAndDifferentCodesAcrossStudents() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID anaFirst = fixture.submitted(quiz, "alumna-ana", true, true);
        final UUID anaSecond = fixture.submitted(quiz, "alumna-ana", false, true);
        final UUID bruno = fixture.submitted(quiz, "alumno-bruno", true, true);
        List.of(anaFirst, anaSecond, bruno).forEach(attempt -> fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS)));

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana", "alumno-bruno"));

        assertThat(fixture.studentOf(anaFirst)).isEqualTo(fixture.studentOf(anaSecond));
        assertThat(fixture.studentOf(anaFirst)).isNotEqualTo(fixture.studentOf(bruno));
    }

    @Test
    @DisplayName("HU19 Escenario 2 / CA3 / D11 - el codigo es un UUID v4: no es el id, ni su hash, ni un UUID derivado")
    void theCodeIsARandomUuidAndNotAHash() throws NoSuchAlgorithmException {
        final String original = "3fa85f64-5717-4562-b3fc-2c963f66afa6";
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, original, true, true);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of(original));

        final String code = fixture.studentOf(attempt);
        assertThat(UUID.fromString(code).version()).isEqualTo(4);
        assertThat(code)
                .isNotEqualTo(original)
                .isNotEqualTo(UUID.nameUUIDFromBytes(original.getBytes(StandardCharsets.UTF_8)).toString())
                .isNotEqualTo(hex("SHA-256", original))
                .isNotEqualTo(hex("MD5", original))
                .doesNotContain(hex("MD5", original).substring(0, 8));
    }

    @Test
    @DisplayName("HU19 Escenario 2 / CA3 / D11 - no es determinista: el mismo id anonimizado dos veces da codigos distintos")
    void theSameIdTwiceGivesDifferentCodes() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID first = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdate(first, fixture.yearsAgo(EXPIRED_YEARS));
        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));

        final UUID second = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdate(second, fixture.yearsAgo(EXPIRED_YEARS));
        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));

        assertThat(fixture.studentOf(first)).isNotEqualTo(fixture.studentOf(second));
    }

    @Test
    @DisplayName("HU19 / D11 - anonimizar no toca updated_at: no se puede saber cuando se anonimizo cada fila")
    void anonymizingDoesNotTouchUpdatedAt() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-ana", true, true);
        final Instant old = fixture.yearsAgo(EXPIRED_YEARS);
        fixture.backdate(attempt, old);
        final Object before = updatedAt(attempt);

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));

        assertThat(updatedAt(attempt)).isEqualTo(before);
    }

    @Test
    @DisplayName("HU19 / CA3 - un intento dado de baja tambien se anonimiza: el id no queda en ninguna fila")
    void aLogicallyDeletedAttemptIsAnonymizedToo() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        jdbc.update("UPDATE teoricos.draft_attempt SET deleted_at = ? WHERE delivery_id = ?",
                Timestamp.from(fixture.yearsAgo(EXPIRED_YEARS)), attempt);

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));

        assertThat(fixture.studentOf(attempt)).isNotEqualTo("alumna-ana");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.draft_attempt WHERE student_id = ?",
                Integer.class, "alumna-ana")).isZero();
    }

    // ---------- D13 ----------

    @Test
    @DisplayName("HU19 / D13 - un alumno con actividad dentro del plazo da 409 y no cambia nada")
    void aRecentActivityGives409AndChangesNothing() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdate(attempt, fixture.yearsAgo(RECENT_YEARS));

        assertConflict(List.of("alumna-ana"));

        assertThat(fixture.studentOf(attempt)).isEqualTo("alumna-ana");
        assertThat(runCount()).isZero();
    }

    @Test
    @DisplayName("HU19 / D13 - el cierre de una entrega tambien es actividad: borrador viejo y cierre reciente dan 409")
    void aRecentClosureWithAnOldDraftGives409() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdateDraft(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        fixture.backdateClosure(attempt, fixture.yearsAgo(RECENT_YEARS));

        assertConflict(List.of("alumna-ana"));
    }

    @Test
    @DisplayName("HU19 / D13 - un intento con plazo en el futuro bloquea aunque se haya abierto hace anos")
    void anAttemptWithAFutureDeadlineBlocks() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.openAttempt(quiz, "alumno-bruno", fixture.yearsAgo(EXPIRED_YEARS),
                clock.instant().plusSeconds(86_400));

        assertConflict(List.of("alumno-bruno"));
        assertThat(fixture.studentOf(attempt)).isEqualTo("alumno-bruno");
    }

    @Test
    @DisplayName("HU19 / D13 - un intento abandonado sin plazo y abierto hace mas que el plazo de retencion no bloquea")
    void anAbandonedAttemptOlderThanTheRetentionDoesNotBlock() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.openAttempt(quiz, "alumno-bruno", fixture.yearsAgo(EXPIRED_YEARS), null);

        final AnonymizationRunResponse summary = anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumno-bruno"));

        assertThat(summary.anonymizedAttempts()).isEqualTo(1);
        assertThat(fixture.studentOf(attempt)).isNotEqualTo("alumno-bruno");
    }

    @Test
    @DisplayName("HU19 / D13 - un intento sin plazo abierto dentro del periodo de retencion bloquea")
    void anAttemptWithoutDeadlineOpenedRecentlyBlocks() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        fixture.openAttempt(quiz, "alumno-bruno", fixture.yearsAgo(RECENT_YEARS), null);

        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumno-bruno")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getReason()).contains("open_attempts: 1"));
    }

    @Test
    @DisplayName("HU19 / D13 - todo o nada: si un alumno del lote bloquea, tampoco se anonimiza a los que cumplen")
    void oneBlockingStudentRejectsTheWholeBatch() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID old = fixture.submitted(quiz, "alumna-vieja", true, true);
        fixture.backdate(old, fixture.yearsAgo(EXPIRED_YEARS));
        final UUID recent = fixture.submitted(quiz, "alumna-reciente", true, true);

        assertConflict(List.of("alumna-vieja", "alumna-reciente"));

        assertThat(fixture.studentOf(old)).isEqualTo("alumna-vieja");
        assertThat(fixture.studentOf(recent)).isEqualTo("alumna-reciente");
    }

    // ---------- La regla de D13 dentro del UPDATE (revision del PR #53) ----------

    @Test
    @DisplayName("HU19 / D13 - el UPDATE no reescribe a un alumno con un intento recien abierto, aunque ya se haya validado")
    void theUpdateSkipsAStudentWithAFreshOpenAttempt() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID old = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdate(old, fixture.yearsAgo(EXPIRED_YEARS));
        final UUID fresh = fixture.openAttempt(quiz, "alumna-ana", clock.instant(), null);

        final int changed = replaceDirectly("alumna-ana");

        assertThat(changed).isZero();
        assertThat(fixture.studentOf(old)).isEqualTo("alumna-ana");
        assertThat(fixture.studentOf(fresh)).isEqualTo("alumna-ana");
    }

    @Test
    @DisplayName("HU19 / D13 - el UPDATE no reescribe a un alumno con una entrega cerrada dentro del plazo")
    void theUpdateSkipsAStudentWithARecentClosure() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdateDraft(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        fixture.backdateClosure(attempt, fixture.yearsAgo(RECENT_YEARS));

        assertThat(replaceDirectly("alumna-ana")).isZero();
        assertThat(fixture.studentOf(attempt)).isEqualTo("alumna-ana");
    }

    @Test
    @DisplayName("HU19 / D13 - el UPDATE si reescribe todos los intentos de un alumno que cumple")
    void theUpdateReplacesAStudentThatComplies() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID first = fixture.submitted(quiz, "alumna-ana", true, true);
        final UUID second = fixture.submitted(quiz, "alumna-ana", false, true);
        List.of(first, second).forEach(attempt -> fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS)));

        assertThat(replaceDirectly("alumna-ana")).isEqualTo(2);
        assertThat(fixture.studentOf(first)).isNotEqualTo("alumna-ana");
    }

    // ---------- Re-ejecucion y registro (D12) ----------

    @Test
    @DisplayName("HU19 - repetir el mismo lote da 0 filas: los ids originales ya no estan en la base")
    void runningTheSameBatchAgainChangesNothing() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));
        final String code = fixture.studentOf(attempt);

        final AnonymizationRunResponse again = anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));

        assertThat(again.requestedStudents()).isEqualTo(1);
        assertThat(again.anonymizedStudents()).isZero();
        assertThat(again.anonymizedAttempts()).isZero();
        assertThat(fixture.studentOf(attempt)).isEqualTo(code);
    }

    @Test
    @DisplayName("HU19 / D12 - cada ejecucion queda registrada con quien, cuando y cuanto; ninguna columna tiene ids")
    void eachRunIsRecordedWithoutStudentIds() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana", "desconocido"));

        final List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM teoricos.anonymization_run");
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.get("EXECUTED_BY")).isEqualTo(ADMIN);
            assertThat(row.get("REQUESTED_STUDENTS")).isEqualTo(2);
            assertThat(row.get("ANONYMIZED_STUDENTS")).isEqualTo(1);
            assertThat(row.get("ANONYMIZED_ATTEMPTS")).isEqualTo(1);
            assertThat(row.get("RETENTION_YEARS")).isEqualTo(5);
            assertThat(row.values()).noneMatch(value -> String.valueOf(value).contains("alumna-ana"));
            assertThat(row.values()).noneMatch(value -> String.valueOf(value).contains(fixture.studentOf(attempt)));
        });
    }

    @Test
    @DisplayName("HU19 (extra) - el historial lista las ejecuciones de la mas nueva a la mas vieja, con sus conteos")
    void theHistoryListsRunsNewestFirst() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-ana", true, true);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        final AnonymizationRunResponse first = anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));
        // El orden del fixture debe ser estricto: dos ejecuciones pueden compartir la precision del reloj.
        assertThat(jdbc.update("UPDATE teoricos.anonymization_run SET executed_at = ? WHERE id = ? AND organization_id = ?",
                Timestamp.from(first.executedAt().minusSeconds(1)), first.runId(), TestOrganizations.PRIMARY)).isEqualTo(1);
        final AnonymizationRunResponse second = anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-ana"));

        final AnonymizationRunPageResponse page = anonymizer.history(TestOrganizations.PRIMARY, 0, 20);

        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.items()).extracting(AnonymizationRunResponse::runId)
                .containsExactly(second.runId(), first.runId());
    }

    // ---------- Log (D12) ----------

    @Test
    @DisplayName("HU19 / D12 - el log de la ejecucion tiene conteos y nunca el id original ni el codigo nuevo")
    void theLogHasCountsAndNoIds(final CapturedOutput output) {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, "alumna-log-secreta", true, true);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));

        anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, List.of("alumna-log-secreta"));

        assertThat(output.getAll()).contains("[HU19] Anonimizacion ejecutada").contains("alumnos=1").contains("intentos=1");
        assertThat(output.getAll()).doesNotContain("alumna-log-secreta").doesNotContain(fixture.studentOf(attempt));
    }

    @Test
    @DisplayName("HU19 / D12 - el log de un lote rechazado tiene conteos y no nombra a ningun alumno")
    void theRejectionLogHasNoIds(final CapturedOutput output) {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        fixture.submitted(quiz, "alumna-rechazo-secreta", true, true);

        assertConflict(List.of("alumna-rechazo-secreta"));

        assertThat(output.getAll()).contains("[HU19] Anonimizacion rechazada").contains("bloqueados=1");
        assertThat(output.getAll()).doesNotContain("alumna-rechazo-secreta");
    }

    // ---------- helpers ----------

    private void assertConflict(final List<String> students) {
        assertThatThrownBy(() -> anonymizer.anonymize(TestOrganizations.PRIMARY, ADMIN, students))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).startsWith("student_ids: anonymization.retention_not_met");
                    students.forEach(student -> assertThat(ex.getReason()).doesNotContain(student));
                });
    }

    /**
     * Lo que el CA2 dice que no puede cambiar: nota, estado y contenido de cada correccion y su borrador.
     * Las columnas JSON se leen como texto: el driver de H2 las devuelve como {@code byte[]}, y dos
     * arreglos con el mismo contenido no son {@code equals}.
     */
    private List<Map<String, Object>> academicRecord(final List<UUID> attempts) {
        return attempts.stream()
                .map(attempt -> jdbc.queryForMap("SELECT e.grade, e.status, e.correction, "
                        + "CAST(e.answers_snapshot AS VARCHAR) AS answers_snapshot, e.closed_at, "
                        + "CAST(d.answers AS VARCHAR) AS answers, "
                        + "CAST(d.presented_versions AS VARCHAR) AS presented_versions, d.closed "
                        + "FROM teoricos.evaluation e JOIN teoricos.draft_attempt d ON d.delivery_id = e.delivery_id "
                        + "WHERE e.delivery_id = ?", attempt))
                .toList();
    }

    private List<Map<String, Object>> perQuestion(final UUID attempt) {
        return jdbc.queryForList("SELECT ei.content_item_id, ei.points_assigned, ei.points_obtained, ei.status "
                + "FROM teoricos.evaluation_item ei JOIN teoricos.evaluation e ON e.id = ei.evaluation_id "
                + "WHERE e.delivery_id = ? ORDER BY ei.content_item_id", attempt);
    }

    private BigDecimal average(final AnonymizationFixture.Quiz quiz) {
        return jdbc.queryForObject("SELECT AVG(grade) FROM teoricos.evaluation WHERE content_id = ?",
                BigDecimal.class, quiz.contentId());
    }

    private Object updatedAt(final UUID attempt) {
        return jdbc.queryForObject("SELECT updated_at FROM teoricos.draft_attempt WHERE delivery_id = ?",
                Object.class, attempt);
    }

    /** Llama al UPDATE sin pasar por la validacion del servicio, con el plazo por defecto. */
    private int replaceDirectly(final String student) {
        final Instant now = clock.instant();
        return transactions.execute(status -> drafts.replaceStudentId(TestOrganizations.PRIMARY, student, UUID.randomUUID().toString(), now,
                RetentionRule.cutoff(now, RETENTION_YEARS)));
    }

    private int runCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.anonymization_run", Integer.class);
    }

    private static String hex(final String algorithm, final String value) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}

