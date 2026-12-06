package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionConflictRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class GradeRevisionQueriesTest {
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final Instant RECTIFIED_AT = Instant.parse("2026-10-19T15:10:00Z");

    private final AttemptRepository attempts = mock(AttemptRepository.class);
    private final AttemptGradeRevisionRepository revisions = mock(AttemptGradeRevisionRepository.class);
    private final CourseAccessClient courseAccess = mock(CourseAccessClient.class);
    private GradeRevisionQueries queries;

    @BeforeEach
    void setUp() {
        queries = new GradeRevisionQueries(attempts, revisions, mock(AttemptGradeRevisionConflictRepository.class),
                courseAccess, Clock.systemUTC());
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT_ID).organizationId(TestOrganizations.TEST_ORGANIZATION).challengeId(CHALLENGE_ID).courseId(COURSE_ID).build()));
        List<AttemptGradeRevisionEntity> sampleRevisions = List.of(
                revision(2, AttemptGradeRectification.APPLIED, "80"),
                revision(3, AttemptGradeRectification.APPLIED, "65.5"),
                revision(5, AttemptGradeRectification.PENDING, "90"));
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(sampleRevisions);
        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(sampleRevisions);
    }

    @Test
    void unassignedProfessorCannotReadTheHistoryButAnAdministratorCan() {
        assertThatThrownBy(() -> queries.attemptHistory(CHALLENGE_ID, ATTEMPT_ID,
                new CurrentUser(PROFESSOR_ID, false, TestOrganizations.TEST_ORGANIZATION)))
                .isInstanceOf(CourseAccessDeniedException.class);

        assertThat(queries.attemptHistory(CHALLENGE_ID, ATTEMPT_ID, new CurrentUser(UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION)))
                .hasSize(3);

        when(courseAccess.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION)).thenReturn(true);
        assertThat(queries.attemptHistory(CHALLENGE_ID, ATTEMPT_ID, new CurrentUser(PROFESSOR_ID, false, TestOrganizations.TEST_ORGANIZATION)))
                .hasSize(3);
    }

    @Test
    void attemptOfAnotherOrganizationIsNotFoundEvenForAnAdministrator() {
        assertThatThrownBy(() -> queries.attemptHistory(CHALLENGE_ID, ATTEMPT_ID,
                new CurrentUser(UUID.randomUUID(), true, TestOrganizations.OTHER)))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void attemptOfAnotherChallengeIsNotFound() {
        assertThatThrownBy(() -> queries.attemptHistory(UUID.randomUUID(), ATTEMPT_ID,
                new CurrentUser(UUID.randomUUID(), true, TestOrganizations.TEST_ORGANIZATION)))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void summaryCountsOnlyAppliedRevisionsAndShowsLatestReceivedStatus() {
        assertThat(queries.summary(ATTEMPT_ID)).satisfies(summary -> {
            assertThat(summary.resultRevision()).isEqualTo(3);
            assertThat(summary.sourceRevision()).isEqualTo(3);
            assertThat(summary.sourceQuality()).isEqualByComparingTo("65.5");
            assertThat(summary.rectifiedAt()).isEqualTo(RECTIFIED_AT);
            assertThat(summary.status()).isEqualTo(AttemptGradeRectification.PENDING);
            assertThat(summary.criteria()).isEmpty();
        });

        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        assertThat(queries.summary(ATTEMPT_ID)).isNull();
    }

    @Test
    void summaryExposesOriginalResultWhenOnlyPendingOrConflictRevisionsExist() {
        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of(
                revision(2, AttemptGradeRectification.PENDING, "80")));
        AttemptRectificationSummaryResponse pending = queries.summary(ATTEMPT_ID);
        assertThat(pending.resultRevision()).isEqualTo(1);
        assertThat(pending.sourceRevision()).isEqualTo(1);
        assertThat(pending.source()).isEqualTo("THEORETICAL");
        assertThat(pending.sourceQuality()).isNull();
        assertThat(pending.rectifiedAt()).isNull();
        assertThat(pending.criteria()).isEmpty();
        assertThat(pending.status()).isEqualTo(AttemptGradeRectification.PENDING);
        assertThat(pending.requiredMinimumsMet()).isNull();

        AttemptGradeRevisionEntity conflictRev = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(2)
                .sourceAuditId(UUID.randomUUID().toString()).quality(new BigDecimal("80"))
                .rectifiedAt(RECTIFIED_AT).receivedAt(RECTIFIED_AT)
                .applicationStatus(AttemptGradeRectification.CONFLICT).build();
        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(conflictRev));
        AttemptRectificationSummaryResponse conflict = queries.summary(ATTEMPT_ID);
        assertThat(conflict.resultRevision()).isEqualTo(1);
        assertThat(conflict.sourceRevision()).isEqualTo(1);
        assertThat(conflict.source()).isEqualTo("PRACTICAL");
        assertThat(conflict.sourceQuality()).isNull();
        assertThat(conflict.rectifiedAt()).isNull();
        assertThat(conflict.criteria()).isEmpty();
        assertThat(conflict.status()).isEqualTo(AttemptGradeRectification.CONFLICT);
        assertThat(conflict.requiredMinimumsMet()).isNull();
    }

    @Test
    void summaryUsesHighestSourceRevisionForStatusAndMapsSupersededCorruptLatestToApplied() {
        AttemptGradeRevisionEntity v2Superseded = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(2)
                .sourceAuditId("a2").quality(new BigDecimal("50"))
                .rectifiedAt(RECTIFIED_AT).receivedAt(RECTIFIED_AT.plusSeconds(60))
                .applicationStatus(AttemptGradeRectification.SUPERSEDED).build();
        AttemptGradeRevisionEntity v3Applied = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(3)
                .sourceAuditId("a3").quality(new BigDecimal("80"))
                .rectifiedAt(RECTIFIED_AT).receivedAt(RECTIFIED_AT)
                .applicationStatus(AttemptGradeRectification.APPLIED).build();
        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(v2Superseded, v3Applied));

        AttemptRectificationSummaryResponse summary = queries.summary(ATTEMPT_ID);
        assertThat(summary.resultRevision()).isEqualTo(2);
        assertThat(summary.sourceRevision()).isEqualTo(3);
        assertThat(summary.status()).isEqualTo(AttemptGradeRectification.APPLIED);

        AttemptGradeRevisionEntity corruptSuperseded = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(4)
                .sourceAuditId("a4").quality(new BigDecimal("90"))
                .rectifiedAt(RECTIFIED_AT).receivedAt(RECTIFIED_AT.plusSeconds(120))
                .applicationStatus(AttemptGradeRectification.SUPERSEDED).build();
        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(v3Applied, corruptSuperseded));

        Logger logger = (Logger) LoggerFactory.getLogger(AttemptRectificationSummaries.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            AttemptRectificationSummaryResponse corruptSummary = queries.summary(ATTEMPT_ID);
            assertThat(corruptSummary.status()).isEqualTo(AttemptGradeRectification.APPLIED);
            assertThat(corruptSummary.sourceRevision()).isEqualTo(3);
            assertThat(appender.list).anySatisfy(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).contains("GRADE_REVISION_SUPERSEDED_AS_LATEST");
            });
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void summaryDerivesMotorAuthoritativeCriterionValuesAndPreservesDimensions() {
        AttemptGradeRevisionEntity criterionRev = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(2)
                .sourceAuditId("a2").quality(new BigDecimal("80.00")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.APPLIED)
                .criteria(List.of(
                        AttemptGradeRevisionCriterionEntity.builder()
                                .criterionId("c1").kind("CRITERION").label("Tests")
                                .weight(new BigDecimal("60")).effectiveWeight(new BigDecimal("60"))
                                .score(new BigDecimal("80")).contribution(new BigDecimal("99.99"))
                                .minimum(new BigDecimal("70")).minimumMet(Boolean.FALSE)
                                .notApplicable(false).source("DETERMINISTIC").build()))
                .build();
        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(criterionRev));

        AttemptRectificationSummaryResponse summary = queries.summary(ATTEMPT_ID);
        assertThat(summary.criteria()).hasSize(1);
        var row = summary.criteria().getFirst();
        assertThat(row.kind()).isEqualTo("CRITERION");
        assertThat(row.source()).isEqualTo(CriterionSource.DETERMINISTIC);
        assertThat(row.contribution()).isEqualByComparingTo("48.00");
        assertThat(row.minimumMet()).isTrue();
        assertThat(row.capped()).isNull();

        AttemptGradeRevisionEntity dimensionRev = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(2)
                .sourceAuditId("a2").quality(new BigDecimal("39.20")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.APPLIED)
                .criteria(List.of(
                        AttemptGradeRevisionCriterionEntity.builder()
                                .criterionId("CORRECTNESS").kind("DIMENSION").label("Correctness")
                                .weight(new BigDecimal("80")).effectiveWeight(new BigDecimal("80"))
                                .score(new BigDecimal("49")).contribution(new BigDecimal("39.20"))
                                .notApplicable(false).capped(Boolean.FALSE).build(),
                        AttemptGradeRevisionCriterionEntity.builder()
                                .criterionId("STYLE").kind("DIMENSION").label("Style")
                                .weight(new BigDecimal("20")).effectiveWeight(new BigDecimal("20"))
                                .score(new BigDecimal("100")).contribution(BigDecimal.ZERO)
                                .notApplicable(false).capped(Boolean.TRUE).build()))
                .build();
        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(dimensionRev));

        AttemptRectificationSummaryResponse dimSummary = queries.summary(ATTEMPT_ID);
        assertThat(dimSummary.criteria()).hasSize(2);
        assertThat(dimSummary.criteria().get(0).criterionId()).isEqualTo("CORRECTNESS");
        assertThat(dimSummary.criteria().get(0).capped()).isFalse();
        assertThat(dimSummary.criteria().get(1).criterionId()).isEqualTo("STYLE");
        assertThat(dimSummary.criteria().get(1).capped()).isTrue();
        assertThat(dimSummary.criteria().get(1).contribution()).isEqualByComparingTo("0");
        assertThat(dimSummary.requiredMinimumsMet()).isNull();
    }

    @Test
    void summaryFoldsEffectiveRequiredMinimumsAcrossAppliedRevisionsAndIgnoresUnapplied() {
        AttemptGradeRevisionEntity rev2CriteriaMetWithoutSourceFlag = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(2)
                .sourceAuditId("a2").quality(new BigDecimal("80.00")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.APPLIED)
                .requiredMinimumsMet(null)
                .criteria(List.of(criterionRow("c1", "80", "70")))
                .build();
        AttemptGradeRevisionEntity rev3Global = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(3)
                .sourceAuditId("a3").quality(new BigDecimal("82.00")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.APPLIED)
                .requiredMinimumsMet(null)
                .build();
        AttemptGradeRevisionEntity rev4Global = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(4)
                .sourceAuditId("a4").quality(new BigDecimal("85.00")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.APPLIED)
                .requiredMinimumsMet(null)
                .build();
        AttemptGradeRevisionEntity rev5PendingContrary = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(5)
                .sourceAuditId("a5").quality(new BigDecimal("40.00")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.PENDING)
                .requiredMinimumsMet(Boolean.FALSE)
                .criteria(List.of(criterionRow("c1", "40", "70")))
                .build();
        AttemptGradeRevisionEntity rev6ConflictContrary = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(6)
                .sourceAuditId("a6").quality(new BigDecimal("30.00")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.CONFLICT)
                .requiredMinimumsMet(Boolean.FALSE)
                .criteria(List.of(criterionRow("c1", "30", "70")))
                .build();

        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(rev2CriteriaMetWithoutSourceFlag, rev3Global, rev4Global,
                        rev5PendingContrary, rev6ConflictContrary));

        AttemptRectificationSummaryResponse inheritedTrue = queries.summary(ATTEMPT_ID);
        assertThat(inheritedTrue.requiredMinimumsMet()).isTrue();
        assertThat(inheritedTrue.sourceRevision()).isEqualTo(4);
        assertThat(inheritedTrue.criteria()).isEmpty();
        assertThat(inheritedTrue.status()).isEqualTo(AttemptGradeRectification.CONFLICT);

        AttemptGradeRevisionEntity rev5Dimension = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(5)
                .sourceAuditId("a5d").quality(new BigDecimal("50.00")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.APPLIED)
                .criteria(List.of(AttemptGradeRevisionCriterionEntity.builder()
                        .criterionId("CORRECTNESS").kind("DIMENSION").label("Correctness")
                        .weight(new BigDecimal("100")).effectiveWeight(new BigDecimal("100"))
                        .score(new BigDecimal("50")).contribution(new BigDecimal("50.00"))
                        .notApplicable(false).capped(Boolean.FALSE).build()))
                .build();
        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(rev2CriteriaMetWithoutSourceFlag, rev5Dimension));
        assertThat(queries.summary(ATTEMPT_ID).requiredMinimumsMet()).isTrue();

        AttemptGradeRevisionEntity rev2CriteriaFailed = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(2)
                .sourceAuditId("a2f").quality(new BigDecimal("50.00")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.APPLIED)
                .criteria(List.of(criterionRow("c1", "50", "70")))
                .build();
        AttemptGradeRevisionEntity rev3NoMinimumCriteria = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID()).attemptId(ATTEMPT_ID).source("PRACTICAL").sourceRevision(3)
                .sourceAuditId("a3n").quality(new BigDecimal("90.00")).rectifiedAt(RECTIFIED_AT)
                .receivedAt(RECTIFIED_AT).applicationStatus(AttemptGradeRectification.APPLIED)
                .criteria(List.of(criterionRow("c1", "90", null)))
                .build();
        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(rev2CriteriaFailed, rev3NoMinimumCriteria));
        assertThat(queries.summary(ATTEMPT_ID).requiredMinimumsMet()).isFalse();

        when(revisions.findWithCriteriaByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(rev3NoMinimumCriteria));
        assertThat(queries.summary(ATTEMPT_ID).requiredMinimumsMet()).isNull();
    }

    private static AttemptGradeRevisionCriterionEntity criterionRow(String id, String score, String minimum) {
        return AttemptGradeRevisionCriterionEntity.builder()
                .criterionId(id).kind("CRITERION").label(id)
                .weight(new BigDecimal("100")).effectiveWeight(new BigDecimal("100"))
                .score(new BigDecimal(score)).contribution(new BigDecimal(score))
                .minimum(minimum == null ? null : new BigDecimal(minimum))
                .notApplicable(false).build();
    }

    private static AttemptGradeRevisionEntity revision(int sourceRevision, String status, String quality) {
        return AttemptGradeRevisionEntity.builder().id(UUID.randomUUID()).attemptId(ATTEMPT_ID)
                .source("THEORETICAL").sourceRevision(sourceRevision).sourceAuditId(UUID.randomUUID().toString())
                .quality(new BigDecimal(quality)).rectifiedAt(RECTIFIED_AT).receivedAt(RECTIFIED_AT)
                .applicationStatus(status).build();
    }
}
