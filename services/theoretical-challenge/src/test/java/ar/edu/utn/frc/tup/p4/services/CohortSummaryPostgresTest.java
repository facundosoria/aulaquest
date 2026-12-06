package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeAppealEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.PendingSummary;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #169 contra el esquema real migrado por Flyway: las consultas del resumen de Teoricos por cohorte agregan en
 * PostgreSQL (una sola fila, sin traer las respuestas al servicio) y respetan los mismos cortes que en H2.
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CohortSummaryPostgresTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);
    private static final UUID COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e20");
    private static final UUID EMPTY_COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e21");
    private static final String TEACHER = "a0000169-0000-4000-8000-000000000101";
    private static final String STUDENT = "a0000169-0000-4000-8000-000000000102";
    private static final BigDecimal POINTS = new BigDecimal("100.00");
    private static final BigDecimal GRADE = new BigDecimal("60.00");
    private static final Duration WINDOW = Duration.ofHours(48);

    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private ManualCorrectionRepository corrections;
    @Autowired private GradeAppealRepository appeals;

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
    }

    @AfterEach
    void cleanup() throws Exception {
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            for (final String table : List.of("grade_appeal", "manual_correction", "evaluation_item", "evaluation",
                    "content_items", "contents", "item_audit", "item_versions", "items")) {
                statement.execute("DELETE FROM teoricos." + table);
            }
        }
    }

    @Test
    @DisplayName("#169: la base devuelve una fila con el total, due_soon, los que tienen plazo y la entrega mas vieja")
    void summarizesThePendingAnswersInOneRow() {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY);
        pending(content, NOW.minus(Duration.ofDays(5)), NOW.plus(Duration.ofHours(24)));
        pending(content, NOW.minus(Duration.ofDays(3)), NOW.plus(Duration.ofHours(72)));
        pending(content, NOW.minus(Duration.ofDays(2)), null);
        pending(content, NOW.minus(Duration.ofDays(9)), NOW.minus(Duration.ofHours(1)));
        pending(content(COHORT, TestOrganizations.OTHER), NOW.minus(Duration.ofDays(20)), NOW.plus(Duration.ofHours(1)));
        graded(content);

        final PendingSummary summary = corrections.summarizePendingInCourse(TestOrganizations.PRIMARY, COHORT, NOW,
                NOW.plus(WINDOW));

        assertThat(summary.total()).isEqualTo(3);
        assertThat(summary.dueSoon()).isEqualTo(1);
        assertThat(summary.withDeadline()).isEqualTo(2);
        assertThat(summary.oldestSubmittedAt()).isEqualTo(NOW.minus(Duration.ofDays(5)));
    }

    @Test
    @DisplayName("#169 (PR #194): due_soon usa finalize_at (HU96) y la entrega mas vieja usa closed_at (HU102)")
    void usesTheQueueCutOffAndTheEngineSubmission() {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY);
        final EvaluationEntity withTeacherCutOff = pending(content, NOW.minus(Duration.ofDays(1)),
                NOW.plus(Duration.ofHours(72)));
        withTeacherCutOff.setFinalizeAt(NOW.plus(Duration.ofHours(24)));
        withTeacherCutOff.setClosedAt(NOW.minus(Duration.ofDays(6)));
        evaluations.saveAndFlush(withTeacherCutOff);
        pending(content, NOW.minus(Duration.ofDays(2)), NOW.plus(Duration.ofHours(72)));

        final PendingSummary summary = corrections.summarizePendingInCourse(TestOrganizations.PRIMARY, COHORT, NOW,
                NOW.plus(WINDOW));

        assertThat(summary.total()).isEqualTo(2);
        assertThat(summary.dueSoon()).isEqualTo(1);
        assertThat(summary.withDeadline()).isEqualTo(2);
        assertThat(summary.oldestSubmittedAt()).isEqualTo(NOW.minus(Duration.ofDays(6)));
    }

    @Test
    @DisplayName("#169: sin pendientes la fila viene en ceros y sin fecha, no vacia")
    void withoutPendingTheRowIsZeros() {
        graded(content(COHORT, TestOrganizations.PRIMARY));

        final PendingSummary summary = corrections.summarizePendingInCourse(TestOrganizations.PRIMARY, COHORT, NOW,
                NOW.plus(WINDOW));

        assertThat(summary).isEqualTo(new PendingSummary(0, 0, 0, null));
    }

    @Test
    @DisplayName("#169: NO_DATA y apelaciones abiertas se resuelven en PostgreSQL acotados a cohorte y organizacion")
    void theoryPresenceAndOpenAppealsAreScoped() {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY);
        appeal(graded(content));
        appeal(graded(content(COHORT, TestOrganizations.OTHER)));
        final ContentEntity deleted = content(EMPTY_COHORT, TestOrganizations.PRIMARY);
        deleted.markDeleted(NOW);
        contents.saveAndFlush(deleted);

        assertThat(contents.hasTheoryInCohort(TestOrganizations.PRIMARY, COHORT)).isTrue();
        assertThat(contents.hasTheoryInCohort(TestOrganizations.PRIMARY, EMPTY_COHORT)).isFalse();
        assertThat(contents.hasTheoryInCohort(TestOrganizations.OTHER, EMPTY_COHORT)).isFalse();
        assertThat(appeals.countPendingInCourse(TestOrganizations.PRIMARY, COHORT, AppealStatus.PENDING)).isEqualTo(1);
    }

    private ContentEntity content(final UUID cohort, final UUID organization) {
        final ItemEntity open = new ItemEntity(organization, TEACHER, NOW);
        open.addVersion("Explica que es un puerto", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}", NOW);
        final ContentEntity content = new ContentEntity(organization, UUID.randomUUID(), TEACHER, NOW);
        content.setCourseCohortId(cohort);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(POINTS);
        content.addItem(items.saveAndFlush(open).getLatestVersion(), 1, POINTS);
        return contents.saveAndFlush(content);
    }

    private EvaluationEntity pending(final ContentEntity content, final Instant submittedAt, final Instant dueAt) {
        final EvaluationEntity evaluation = delivery(content, submittedAt, dueAt, EvaluationStatus.PENDING);
        final EvaluationItemEntity detail = details.saveAndFlush(new EvaluationItemEntity(evaluation.getId(),
                content.getItems().getFirst().getId(), POINTS, null));
        corrections.saveAndFlush(new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(), submittedAt));
        return evaluation;
    }

    private ManualCorrectionEntity graded(final ContentEntity content) {
        final EvaluationEntity evaluation = delivery(content, NOW.minus(Duration.ofDays(4)), null,
                EvaluationStatus.FINAL);
        final EvaluationItemEntity detail = details.saveAndFlush(new EvaluationItemEntity(evaluation.getId(),
                content.getItems().getFirst().getId(), POINTS, GRADE));
        final ManualCorrectionEntity correction = new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(),
                NOW.minus(Duration.ofDays(4)));
        correction.markCorrected(TEACHER, NOW.minus(Duration.ofDays(3)));
        return corrections.saveAndFlush(correction);
    }

    private void appeal(final ManualCorrectionEntity correction) {
        appeals.saveAndFlush(new GradeAppealEntity(UUID.randomUUID(), correction.getId(), STUDENT,
                "Mencione LIFO y el tope, como pide la consigna", GRADE, NOW.minus(Duration.ofDays(1))));
    }

    private EvaluationEntity delivery(final ContentEntity content, final Instant submittedAt, final Instant dueAt,
                                      final String state) {
        final boolean graded = EvaluationStatus.FINAL.equals(state);
        return evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(UUID.randomUUID()).contentId(content.getId()).contentVersion(1).studentId(STUDENT)
                .status(state).correction("DEFERRED").grade(graded ? GRADE : null).createdAt(submittedAt)
                .closedAt(graded ? submittedAt : null).correctionDueAt(dueAt)
                .answersSnapshot("[{\"item_version_id\":" + content.getItems().getFirst().getItemVersion().getId()
                        + ",\"response\":{\"answer\":\"Texto respondido\"}}]").build());
    }
}
