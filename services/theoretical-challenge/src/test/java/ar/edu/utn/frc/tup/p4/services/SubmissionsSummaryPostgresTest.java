package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse.ChallengeCounts;
import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse.Counts;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeAppealEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Resumen de entregas contra el esquema real migrado por Flyway: los tres conteos se agrupan por desafio en
 * PostgreSQL con los mismos criterios que la cola de correccion, las apelaciones y la revision de integridad.
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SubmissionsSummaryPostgresTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);
    private static final UUID COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e30");
    private static final UUID OTHER_COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e31");
    private static final UUID CHALLENGE_A = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID CHALLENGE_B = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final String TEACHER = "a0000170-0000-4000-8000-000000000101";
    private static final String STUDENT = "a0000170-0000-4000-8000-000000000102";
    private static final BigDecimal TOTAL = new BigDecimal("100.00");
    private static final BigDecimal GRADE = new BigDecimal("30.00");

    @Autowired private SubmissionsSummaryService summaries;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private ManualCorrectionRepository corrections;
    @Autowired private GradeAppealRepository appeals;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private IntegrityFlagRepository flags;
    @MockitoBean private CourseBankGuard access;

    /** Los intentos que ya tienen borrador: una alerta apunta al borrador y se crea uno solo por intento. */
    private final Set<UUID> withDraft = new HashSet<>();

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
            for (final String table : List.of("integrity_flag", "grade_appeal", "manual_correction", "evaluation_item",
                    "evaluation", "draft_attempt", "content_items", "contents", "item_audit", "item_versions", "items")) {
                statement.execute("DELETE FROM teoricos." + table);
            }
        }
    }

    @Test
    @DisplayName("Resumen de entregas: no trae pendientes de correccion; una entrega que espera nota no aparece")
    void aPendingSubmissionIsNotPartOfTheSummary() {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY, CHALLENGE_A, 2);
        submission(content, EvaluationStatus.PENDING, null, null);

        final SubmissionsSummaryResponse summary = summarize(true);

        assertThat(summary.totals()).isEqualTo(new Counts(0, 0L));
        assertThat(summary.challenges().content()).isEmpty();
    }

    @Test
    @DisplayName("Resumen de entregas: cuenta las apelaciones pendientes por desafio, sin otra cohorte ni organizacion")
    void countsThePendingAppealsOfTheCourse() {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY, CHALLENGE_A, 1);
        appeal(submission(content, EvaluationStatus.FINAL, GRADE, null));
        appeal(submission(content, EvaluationStatus.FINAL, GRADE, null));
        appeal(submission(content(OTHER_COHORT, TestOrganizations.PRIMARY, CHALLENGE_A, 1), EvaluationStatus.FINAL,
                GRADE, null));
        appeal(submission(content(COHORT, TestOrganizations.OTHER, CHALLENGE_A, 1), EvaluationStatus.FINAL, GRADE,
                null));

        final SubmissionsSummaryResponse summary = summarize(true);

        assertThat(summary.totals()).isEqualTo(new Counts(2, 0L));
        assertThat(summary.challenges().content()).containsExactly(new ChallengeCounts(CHALLENGE_A, 2, 0L));
    }

    @Test
    @DisplayName("Resumen de entregas: agrupa por desafio y deja los contenidos sin desafio al final, con null")
    void groupsByChallengeWithTheUnlinkedLast() {
        appeal(submission(content(COHORT, TestOrganizations.PRIMARY, null, 1), EvaluationStatus.FINAL, GRADE, null));
        appeal(submission(content(COHORT, TestOrganizations.PRIMARY, CHALLENGE_B, 1), EvaluationStatus.FINAL, GRADE,
                null));
        appeal(submission(content(COHORT, TestOrganizations.PRIMARY, CHALLENGE_A, 1), EvaluationStatus.FINAL, GRADE,
                null));

        final SubmissionsSummaryResponse summary = summarize(true);

        assertThat(summary.totals()).isEqualTo(new Counts(3, 0L));
        assertThat(summary.challenges().content()).extracting(ChallengeCounts::challengeId)
                .containsExactly(CHALLENGE_A, CHALLENGE_B, null);
    }

    @Test
    @DisplayName("Resumen de entregas: cuenta entregas con alertas abiertas; dos alertas de la misma cuentan una y "
            + "una descartada no cuenta")
    void countsSubmissionsWithOpenAlerts() {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY, CHALLENGE_A, 2);
        final EvaluationEntity flagged = submission(content, EvaluationStatus.FINAL, GRADE, null);
        flag(flagged, content, 0, IntegrityFlagCode.EXTERNAL_PASTE);
        flag(flagged, content, 1, IntegrityFlagCode.LEFT_EXAM);
        final EvaluationEntity dismissed = submission(content, EvaluationStatus.FINAL, GRADE, null);
        dismiss(flag(dismissed, content, 0, IntegrityFlagCode.EXTERNAL_PASTE));

        final SubmissionsSummaryResponse summary = summarize(true);

        assertThat(summary.totals().openAlerts()).isEqualTo(1L);
        assertThat(summary.challenges().content()).containsExactly(new ChallengeCounts(CHALLENGE_A, 0, 1L));
    }

    @Test
    @DisplayName("Resumen de entregas: sin permiso de integridad las alertas van en null y no se listan sus desafios")
    void withoutIntegrityTheAlertsAreNull() {
        final ContentEntity content = content(COHORT, TestOrganizations.PRIMARY, CHALLENGE_A, 1);
        final EvaluationEntity flagged = submission(content, EvaluationStatus.FINAL, GRADE, null);
        flag(flagged, content, 0, IntegrityFlagCode.EXTERNAL_PASTE);

        final SubmissionsSummaryResponse summary = summarize(false);

        assertThat(summary.totals()).isEqualTo(new Counts(0, null));
        assertThat(summary.challenges().content()).isEmpty();
    }

    @Test
    @DisplayName("Resumen de entregas: pagina los desafios y los totales suman todas las paginas")
    void pagesTheChallengesAndKeepsTheTotals() {
        appeal(submission(content(COHORT, TestOrganizations.PRIMARY, CHALLENGE_A, 1), EvaluationStatus.FINAL, GRADE,
                null));
        appeal(submission(content(COHORT, TestOrganizations.PRIMARY, CHALLENGE_B, 1), EvaluationStatus.FINAL, GRADE,
                null));

        final SubmissionsSummaryResponse second = summaries.summarize(TestOrganizations.PRIMARY, COHORT, TEACHER, true,
                1, 1);

        assertThat(second.totals().openAppeals()).isEqualTo(2);
        assertThat(second.challenges().content()).extracting(ChallengeCounts::challengeId).containsExactly(CHALLENGE_B);
        assertThat(second.challenges().totalElements()).isEqualTo(2);
        assertThat(second.challenges().totalPages()).isEqualTo(2);
    }

    private SubmissionsSummaryResponse summarize(final boolean withAlerts) {
        return summaries.summarize(TestOrganizations.PRIMARY, COHORT, TEACHER, withAlerts, 0, 20);
    }

    private ContentEntity content(final UUID cohort, final UUID organization, final UUID challenge,
                                  final int questions) {
        final ContentEntity content = new ContentEntity(organization, UUID.randomUUID(), TEACHER, NOW);
        content.setCourseCohortId(cohort);
        content.setChallengeId(challenge);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(TOTAL);
        final BigDecimal each = TOTAL.divide(BigDecimal.valueOf(questions), 2, RoundingMode.UNNECESSARY);
        for (int order = 1; order <= questions; order++) {
            final ItemEntity open = new ItemEntity(organization, TEACHER, NOW);
            open.addVersion("Explica que es un puerto " + order, ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}",
                    "{}", NOW);
            content.addItem(items.saveAndFlush(open).getLatestVersion(), order, each);
        }
        return contents.saveAndFlush(content);
    }

    /**
     * Una entrega con una respuesta abierta por pregunta del contenido.
     *
     * @param firstScore la nota de la primera respuesta, o null si espera nota; las demas esperan nota si la entrega
     *                   esta pendiente
     */
    private EvaluationEntity submission(final ContentEntity content, final String state, final BigDecimal firstScore,
                                        final Instant dueAt) {
        final boolean graded = EvaluationStatus.FINAL.equals(state);
        final EvaluationEntity evaluation = evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(UUID.randomUUID()).contentId(content.getId()).contentVersion(1).studentId(STUDENT)
                .status(state).correction("DEFERRED").grade(graded ? GRADE : null).createdAt(NOW.minus(Duration.ofDays(1)))
                .closedAt(NOW.minus(Duration.ofDays(1))).correctionDueAt(dueAt).answersSnapshot("[]").build());
        for (int index = 0; index < content.getItems().size(); index++) {
            final BigDecimal score = graded ? GRADE : index == 0 ? firstScore : null;
            final EvaluationItemEntity detail = details.saveAndFlush(new EvaluationItemEntity(evaluation.getId(),
                    content.getItems().get(index).getId(), content.getItems().get(index).getPoints(), score));
            final ManualCorrectionEntity correction = new ManualCorrectionEntity(UUID.randomUUID(), detail.getId(),
                    NOW.minus(Duration.ofDays(1)));
            if (score != null) {
                correction.markCorrected(TEACHER, NOW.minus(Duration.ofHours(2)));
            }
            corrections.saveAndFlush(correction);
        }
        return evaluation;
    }

    private void appeal(final EvaluationEntity evaluation) {
        final Long detail = details.findByEvaluationId(evaluation.getId()).getFirst().getId();
        final ManualCorrectionEntity correction = corrections.findAll().stream()
                .filter(entry -> detail.equals(entry.getEvaluationItemId())).findFirst().orElseThrow();
        appeals.saveAndFlush(new GradeAppealEntity(UUID.randomUUID(), correction.getId(), STUDENT,
                "Mencione LIFO y el tope, como pide la consigna", GRADE, NOW.minus(Duration.ofHours(1))));
    }

    private IntegrityFlagEntity flag(final EvaluationEntity evaluation, final ContentEntity content, final int question,
                                     final IntegrityFlagCode code) {
        if (withDraft.add(evaluation.getDeliveryId())) {
            drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                    .deliveryId(evaluation.getDeliveryId()).contentId(content.getId()).studentId(STUDENT)
                    .createdAt(NOW).updatedAt(NOW).build());
        }
        return flags.saveAndFlush(new IntegrityFlagEntity(UUID.randomUUID(), evaluation.getDeliveryId(),
                evaluation.getId(), content.getItems().get(question).getItemVersion().getId(), code, "{}", NOW));
    }

    private void dismiss(final IntegrityFlagEntity flag) {
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            statement.execute("UPDATE teoricos.integrity_flag SET status = 'DISMISSED' WHERE id = '" + flag.getId() + "'");
        } catch (final Exception failure) {
            throw new IllegalStateException(failure);
        }
    }
}
