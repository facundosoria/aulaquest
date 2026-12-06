package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.PublishedGrade;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Configuration;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Item;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.ReferenceType;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationItemKey;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.GradeRectifiedPayload;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanAttemptPinJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanSelectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingRecalculationItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingRecalculationJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Bulk grade recalculation: the outcome of each attempt, the refusals before any change, and the resolution of
 * conflicts. The repositories are mocked; the real adjustment service appends the revisions and queues the events.
 */
@SuppressWarnings("PMD.CommentSize")
class GradingRecalculationServiceTest {

    private static final String CHALLENGE = "challenge-v";
    private static final String ATTEMPT = "attempt-1";
    private static final String PROFESSOR = "professor-1";
    private static final String OTHER_PROFESSOR = "professor-2";
    private static final String READ_ONLY_TEACHER = "reader";
    private static final String COHORT = "cohort-1";
    private static final UUID ORIGINAL = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TARGET = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID RUN = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID OTHER_VERSION = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID RECALCULATION = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    private static final BigDecimal PUBLISHED = new BigDecimal("70.00");
    private static final BigDecimal MANUAL = new BigDecimal("75.00");
    private static final String REASON = "The new weights favour the tests";
    private static final BigDecimal PASSING = new BigDecimal("60.00");
    private static final String ITEM_A = "a";
    private static final String ITEM_B = "b";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private AttemptGradeAdjustmentRepository adjustmentRepository;
    private EventPublisher events;
    private PracticalChallengeJpaRepository challenges;
    private GradingPlanVersionJpaRepository versions;
    private GradingPlanSelectionJpaRepository selections;
    private GradingPlanAttemptPinJpaRepository pins;
    private GradingPlanRunJpaRepository runs;
    private GradingPlanRunItemJpaRepository runItems;
    private ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository corrections;
    private GradingRecalculationJpaRepository headers;
    private GradingRecalculationItemJpaRepository items;
    private GradingRecalculationService service;
    private AttemptGradeAdjustmentService adjustments;
    private TeachingMembershipPort memberships;

    @BeforeEach
    void setUp() {
        adjustmentRepository = mock(AttemptGradeAdjustmentRepository.class);
        events = mock(EventPublisher.class);
        corrections = mock(ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository.class);
        adjustments = new AttemptGradeAdjustmentService(adjustmentRepository, corrections,
                Clock.fixed(NOW, ZoneOffset.UTC), events);
        challenges = mock(PracticalChallengeJpaRepository.class);
        versions = mock(GradingPlanVersionJpaRepository.class);
        selections = mock(GradingPlanSelectionJpaRepository.class);
        pins = mock(GradingPlanAttemptPinJpaRepository.class);
        var projections = mock(GradingPlanLlmProjectionJpaRepository.class);
        runs = mock(GradingPlanRunJpaRepository.class);
        runItems = mock(GradingPlanRunItemJpaRepository.class);
        headers = mock(GradingRecalculationJpaRepository.class);
        items = mock(GradingRecalculationItemJpaRepository.class);
        memberships = mock(TeachingMembershipPort.class);
        service = new GradingRecalculationService(adjustments, adjustmentRepository, challenges, versions, selections,
                pins, projections, runs, runItems, corrections, headers, items, mock(PlatformTransactionManager.class),
                Clock.fixed(NOW, ZoneOffset.UTC),
                new ChallengeAccessPolicy(new RequestTeachingMemberships(memberships)));

        when(challenges.findByIdWithType(CHALLENGE)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(CHALLENGE).userCreatorId(PROFESSOR).build()));
        when(versions.findById(TARGET)).thenReturn(Optional.of(version(TARGET, document("80", "20"))));
        when(versions.findById(ORIGINAL)).thenReturn(Optional.of(version(ORIGINAL, document("50", "50"))));
        var selection = new GradingPlanSelectionEntity(CHALLENGE, TARGET);
        selection.activate(TARGET);
        when(selections.findById(CHALLENGE)).thenReturn(Optional.of(selection));
        when(pins.findRecalculable(CHALLENGE)).thenReturn(List.of(new GradingPlanAttemptPinEntity(ATTEMPT, CHALLENGE,
                ORIGINAL)));
        when(projections.findByPlanVersionIdOrderByItemId(any())).thenReturn(List.of());
        when(adjustmentRepository.planPinned(ATTEMPT)).thenReturn(true);
        when(adjustmentRepository.findPlanPublication(ATTEMPT)).thenReturn(Optional.of(RUN));
        when(adjustmentRepository.findPublishedGrade(ATTEMPT))
                .thenReturn(Optional.of(new PublishedGrade(PUBLISHED, RUN, "COMPLETED", null)));
        when(adjustmentRepository.findLatest(ATTEMPT)).thenReturn(Optional.empty());
        when(adjustmentRepository.nextRevision(ATTEMPT)).thenReturn(2);
        var run = mock(GradingPlanRunEntity.class);
        when(run.getId()).thenReturn(RUN);
        when(runs.findByAttemptId(ATTEMPT)).thenReturn(Optional.of(run));
        var itemA = runItem(ITEM_A, "80");
        var itemB = runItem(ITEM_B, "60");
        when(runItems.findAllByRunIdOrderByItemId(RUN)).thenReturn(List.of(itemA, itemB));
        when(headers.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(headers.findById(any())).thenAnswer(invocation -> Optional.of(new GradingRecalculationEntity(
                invocation.getArgument(0), CHALLENGE, TARGET, PROFESSOR, REASON, 1, NOW)));
        when(items.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void aGradeUpIsAppliedAsARecalculationRevisionAndPublishesTheEvent() {
        recalculate();

        GradeAdjustment appended = insertedAdjustment();
        assertThat(appended.origin()).isEqualTo(GradeAdjustmentOrigin.RECALCULATION);
        assertThat(appended.recalculationId()).isNotNull();
        assertThat(appended.quality()).isEqualByComparingTo("76.00");
        assertThat(appended.previousQuality()).isEqualByComparingTo("70.00");
        assertThat(appended.reason()).isEqualTo(REASON);
        assertThat(appended.performedBy()).isEqualTo(PROFESSOR);
        ArgumentCaptor<GradeRectifiedPayload> payload = ArgumentCaptor.forClass(GradeRectifiedPayload.class);
        verify(events).publishGradeRectified(payload.capture());
        assertThat(payload.getValue().quality()).isEqualByComparingTo("76.00");
        assertThat(outcomeStatus()).isEqualTo(GradingRecalculationItemEntity.APPLIED);
    }

    private void givenTheGateOfTheOriginalDelivery(Boolean met) {
        UUID execution = UUID.randomUUID();
        var run = mock(GradingPlanRunEntity.class);
        when(run.getId()).thenReturn(RUN);
        when(run.getExecutionId()).thenReturn(execution);
        when(runs.findByAttemptId(ATTEMPT)).thenReturn(Optional.of(run));
        when(corrections.findByExecutionId(execution)).thenReturn(Optional.of(
                ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity.builder().typeGateMet(met).build()));
    }

    @Test
    void aRecalculationNeverRaisesTheGradeOfARunWhoseMandatoryGateFailed() {
        givenTheGateOfTheOriginalDelivery(false);

        recalculate();

        assertThat(insertedAdjustment().quality()).isEqualByComparingTo("0.00");
        assertThat(outcomeStatus()).isEqualTo(GradingRecalculationItemEntity.APPLIED);
    }

    @Test
    void aGateThatHeldLeavesTheRecalculatedGradeAsTheWeightsComputeIt() {
        givenTheGateOfTheOriginalDelivery(true);

        recalculate();

        assertThat(insertedAdjustment().quality()).isEqualByComparingTo("76.00");
    }

    @Test
    void aGradeDownIsAlsoApplied() {
        when(versions.findById(TARGET)).thenReturn(Optional.of(version(TARGET, document("20", "80"))));

        recalculate();

        assertThat(insertedAdjustment().quality()).isEqualByComparingTo("64.00");
        verify(events).publishGradeRectified(any());
        assertThat(outcomeStatus()).isEqualTo(GradingRecalculationItemEntity.APPLIED);
    }

    @Test
    void theSameGradeIsUnchangedWithoutAnyRevisionOrEvent() {
        when(versions.findById(TARGET)).thenReturn(Optional.of(version(TARGET, document("50", "50"))));

        recalculate();

        verify(adjustmentRepository, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
        assertThat(outcomeStatus()).isEqualTo(GradingRecalculationItemEntity.UNCHANGED);
    }

    @Test
    void aLatestManualRevisionIsAConflictAndNothingIsAppended() {
        var manual = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 2, PUBLISHED, MANUAL, "manual", OTHER_PROFESSOR,
                NOW, RUN, null, GradeAdjustmentOrigin.MANUAL, null, false);
        when(adjustmentRepository.findLatest(ATTEMPT)).thenReturn(Optional.of(manual));
        when(adjustmentRepository.nextRevision(ATTEMPT)).thenReturn(3);

        recalculate();

        verify(adjustmentRepository, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
        assertThat(outcomeStatus()).isEqualTo(GradingRecalculationItemEntity.CONFLICT);
        assertThat(savedItem().getBaseRevision()).isEqualTo(2);
    }

    @Test
    void onlyThePinsReturnedByTheRecalculableQueryAreProcessed() {
        when(pins.findRecalculable(CHALLENGE)).thenReturn(List.of());

        service.recalculate(CHALLENGE, TARGET, REASON, PROFESSOR);

        verify(items, never()).save(any());
        verify(adjustmentRepository, never()).insert(any());
    }

    @Test
    void aPreviewReportsTheAffectedAttemptsAndNeverChangesAnything() {
        var preview = service.preview(CHALLENGE, TARGET, PROFESSOR);

        assertThat(preview.affectedCount()).isEqualTo(1);
        assertThat(preview.compatible()).isTrue();
        assertThat(preview.pinnedVersions()).singleElement()
                .satisfies(version -> assertThat(version.planVersionId()).isEqualTo(ORIGINAL));
        verify(adjustmentRepository, never()).insert(any());
    }

    @Test
    void aVersionThatAddsAnItemIsRefusedBeforeAnythingIsWritten() {
        when(versions.findById(TARGET)).thenReturn(Optional.of(version(TARGET, document("50", "30", "20"))));

        assertThatThrownBy(() -> service.recalculate(CHALLENGE, TARGET, REASON, PROFESSOR))
                .isInstanceOf(GradingRecalculationRejectedException.class)
                .satisfies(error -> assertThat(((GradingRecalculationRejectedException) error).problems()).isNotEmpty());
        verify(headers, never()).save(any());
    }

    @Test
    void aBlankReasonIsRejected() {
        assertThatThrownBy(() -> service.recalculate(CHALLENGE, TARGET, "   ", PROFESSOR))
                .isInstanceOf(GradingRecalculationRejectedException.class);
        verify(headers, never()).save(any());
    }

    @Test
    void withoutACohortANonCreatorGetsNotFoundForPreviewAndRecalculation() {
        assertThatThrownBy(() -> service.preview(CHALLENGE, TARGET, OTHER_PROFESSOR))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.recalculate(CHALLENGE, TARGET, REASON, OTHER_PROFESSOR))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(headers, never()).save(any());
    }

    @Test
    void aChallengeOfAnotherOrganizationAnswersTheNormalNotFoundForEveryRecalculationAccess() {
        var organizations = mock(ar.edu.utn.frc.tup.p4.config.OrganizationAccess.class);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException())
                .when(organizations).requireChallenge(any());
        var policy = new ChallengeAccessPolicy(new RequestTeachingMemberships(memberships));
        policy.setOrganizationAccess(organizations);
        var guarded = new GradingRecalculationService(adjustments, adjustmentRepository, challenges, versions,
                selections, pins, mock(GradingPlanLlmProjectionJpaRepository.class), runs, runItems, corrections, headers, items,
                mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC), policy);
        when(headers.findById(RECALCULATION)).thenReturn(Optional.of(new GradingRecalculationEntity(RECALCULATION,
                CHALLENGE, TARGET, PROFESSOR, REASON, 1, NOW)));

        assertThatThrownBy(() -> guarded.preview(CHALLENGE, TARGET, PROFESSOR))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class);
        assertThatThrownBy(() -> guarded.recalculate(CHALLENGE, TARGET, REASON, PROFESSOR))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class);
        assertThatThrownBy(() -> guarded.find(RECALCULATION, PROFESSOR))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class);
        verify(headers, never()).save(any());
    }

    @Test
    void missingAndForeignOrganizationRowsAnswerTheSameGenericNotFoundWhenEnforced() {
        var organizations = mock(ar.edu.utn.frc.tup.p4.config.OrganizationAccess.class);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException())
                .when(organizations).requireChallenge(any());
        when(organizations.missingResource(any()))
                .thenAnswer(invocation -> new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException());
        var policy = new ChallengeAccessPolicy(new RequestTeachingMemberships(memberships));
        policy.setOrganizationAccess(organizations);
        var guarded = new GradingRecalculationService(adjustments, adjustmentRepository, challenges, versions,
                selections, pins, mock(GradingPlanLlmProjectionJpaRepository.class), runs, runItems, corrections, headers, items,
                mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC), policy);
        UUID unknown = UUID.randomUUID();
        when(headers.findById(RECALCULATION)).thenReturn(Optional.of(new GradingRecalculationEntity(RECALCULATION,
                CHALLENGE, TARGET, PROFESSOR, REASON, 1, NOW)));
        when(headers.findById(unknown)).thenReturn(Optional.empty());
        when(challenges.findByIdWithType("missing-challenge")).thenReturn(Optional.empty());

        List<Runnable> foreign = List.of(
                () -> guarded.preview(CHALLENGE, TARGET, PROFESSOR),
                () -> guarded.recalculate(CHALLENGE, TARGET, REASON, PROFESSOR),
                () -> guarded.find(RECALCULATION, PROFESSOR),
                () -> guarded.resolve(RECALCULATION, ATTEMPT, GradingRecalculationService.KEEP_MANUAL, PROFESSOR));
        List<Runnable> missing = List.of(
                () -> guarded.preview("missing-challenge", TARGET, PROFESSOR),
                () -> guarded.recalculate("missing-challenge", TARGET, REASON, PROFESSOR),
                () -> guarded.find(unknown, PROFESSOR),
                () -> guarded.resolve(unknown, ATTEMPT, GradingRecalculationService.KEEP_MANUAL, PROFESSOR));
        for (int i = 0; i < foreign.size(); i++) {
            Throwable other = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    foreign.get(i)::run);
            Throwable absent = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                    missing.get(i)::run);
            assertThat(absent).isExactlyInstanceOf(other.getClass()).hasMessage(other.getMessage());
            assertThat(absent).isExactlyInstanceOf(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class);
        }
    }

    @Test
    void aProfessorOfTheCohortPreviewsAndRecalculatesTheChallengeWhoeverCreatedIt() {
        givenCohortChallenge();
        teach(OTHER_PROFESSOR, TeachingRole.PROFESSOR);

        assertThat(service.preview(CHALLENGE, TARGET, OTHER_PROFESSOR).affectedCount()).isEqualTo(1);
        var result = service.recalculate(CHALLENGE, TARGET, REASON, OTHER_PROFESSOR);
        assertThat(result.header().getStatus()).isEqualTo(GradingRecalculationEntity.COMPLETED);
    }

    @Test
    void aReadOnlyTeacherOfTheCohortPreviewsAndReadsButIsForbiddenToRecalculateAndResolve() {
        givenConflict();
        givenCohortChallenge();
        teach(READ_ONLY_TEACHER, TeachingRole.PROFESSOR_READ_ONLY);

        assertThat(service.preview(CHALLENGE, TARGET, READ_ONLY_TEACHER).affectedCount()).isEqualTo(1);
        assertThat(service.find(RECALCULATION, READ_ONLY_TEACHER)).isNotNull();
        assertThatThrownBy(() -> service.recalculate(CHALLENGE, TARGET, REASON, READ_ONLY_TEACHER))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> service.resolve(RECALCULATION, ATTEMPT, GradingRecalculationService.KEEP_MANUAL,
                READ_ONLY_TEACHER)).isInstanceOf(PracticalChallengeEditForbiddenException.class);
        verify(headers, never()).save(any());
        verify(items, never()).save(any());
    }

    @Test
    void aCreatorWithoutTheCohortGetsNotFoundOnTheChallengeAndTheRecalculationsOfIt() {
        givenCohortChallenge();
        when(headers.findById(RECALCULATION)).thenReturn(Optional.of(new GradingRecalculationEntity(RECALCULATION,
                CHALLENGE, TARGET, PROFESSOR, REASON, 1, NOW)));

        assertThatThrownBy(() -> service.preview(CHALLENGE, TARGET, PROFESSOR))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.recalculate(CHALLENGE, TARGET, REASON, PROFESSOR))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.find(RECALCULATION, PROFESSOR))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(headers, never()).save(any());
    }

    @Test
    void aVersionThatIsNotTheActiveOneIsRejected() {
        var selection = new GradingPlanSelectionEntity(CHALLENGE, TARGET);
        selection.activate(OTHER_VERSION);
        when(selections.findById(CHALLENGE)).thenReturn(Optional.of(selection));

        assertThatThrownBy(() -> service.preview(CHALLENGE, TARGET, PROFESSOR))
                .isInstanceOf(GradingRecalculationRejectedException.class);
        assertThatThrownBy(() -> service.recalculate(CHALLENGE, TARGET, REASON, PROFESSOR))
                .isInstanceOf(GradingRecalculationRejectedException.class);
        verify(headers, never()).save(any());
    }

    @Test
    void takingTheRecalculatedGradeAppendsARevisionAndPublishesIt() {
        givenConflict();
        when(adjustmentRepository.nextRevision(ATTEMPT)).thenReturn(3);

        var resolved = service.resolve(RECALCULATION, ATTEMPT, GradingRecalculationService.TAKE_RECALCULATED, PROFESSOR);

        GradeAdjustment appended = insertedAdjustment();
        assertThat(appended.origin()).isEqualTo(GradeAdjustmentOrigin.RECALCULATION);
        assertThat(appended.quality()).isEqualByComparingTo("76.00");
        assertThat(appended.previousQuality()).isEqualByComparingTo("75.00");
        verify(events).publishGradeRectified(any());
        assertThat(resolved.getStatus()).isEqualTo(GradingRecalculationItemEntity.RESOLVED);
        assertThat(resolved.getResolution()).isEqualTo(GradingRecalculationService.TAKE_RECALCULATED);
        assertThat(resolved.getResolvedBy()).isEqualTo(PROFESSOR);
    }

    @Test
    void takingARecalculationWithAStaleBaseRevisionIsRejectedWithoutAppending() {
        givenConflict();
        var newerManual = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 3, MANUAL,
                new BigDecimal("80.00"), "newer manual grade", OTHER_PROFESSOR, NOW, RUN, null,
                GradeAdjustmentOrigin.MANUAL, null, false);
        when(adjustmentRepository.findLatest(ATTEMPT)).thenReturn(Optional.of(newerManual));

        assertThatThrownBy(() -> service.resolve(RECALCULATION, ATTEMPT,
                GradingRecalculationService.TAKE_RECALCULATED, PROFESSOR))
                .isInstanceOf(GradingRecalculationConflictException.class)
                .hasMessage("The attempt grade changed after the recalculation; recalculate again")
                .extracting(failure -> ((GradingRecalculationConflictException) failure).getErrorCode())
                .isEqualTo(ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_GRADING_RECALCULATION_ITEM_STALE);

        verify(adjustmentRepository, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    @Test
    void keepingTheManualGradeAppendsNothing() {
        givenConflict();

        var resolved = service.resolve(RECALCULATION, ATTEMPT, GradingRecalculationService.KEEP_MANUAL, PROFESSOR);

        verify(adjustmentRepository, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
        verify(adjustmentRepository).lockAttempt(ATTEMPT);
        assertThat(resolved.getStatus()).isEqualTo(GradingRecalculationItemEntity.RESOLVED);
        assertThat(resolved.getResolution()).isEqualTo(GradingRecalculationService.KEEP_MANUAL);
    }

    @Test
    void resolvingAnOutcomeThatIsNotAConflictIsRejected() {
        var applied = new GradingRecalculationItemEntity(new GradingRecalculationItemKey(RECALCULATION, ATTEMPT),
                GradingRecalculationItemEntity.APPLIED, null, 1, PUBLISHED, new BigDecimal("76.00"));
        when(items.findById(new GradingRecalculationItemKey(RECALCULATION, ATTEMPT))).thenReturn(Optional.of(applied));

        assertThatThrownBy(() -> service.resolve(RECALCULATION, ATTEMPT, GradingRecalculationService.KEEP_MANUAL,
                PROFESSOR)).isInstanceOf(GradingRecalculationConflictException.class);
        verify(adjustmentRepository, never()).insert(any());
    }

    @Test
    void anAttemptWithoutAnAnnouncedBaseIsSkippedAndNotWritten() {
        when(adjustmentRepository.planPinned(ATTEMPT)).thenReturn(false);
        when(adjustmentRepository.findPublishedGrade(ATTEMPT)).thenReturn(Optional.empty());

        recalculate();

        verify(adjustmentRepository, never()).insert(any());
        assertThat(outcomeStatus()).isEqualTo(GradingRecalculationItemEntity.SKIPPED);
        assertThat(savedItem().getSkipReason()).isEqualTo(GradingRecalculationService.SKIP_BASE_UNAVAILABLE);
    }

    @Test
    void manualCriteriaAndDimensionRevisionsConflictWithoutAppendingAndRespectBothResolutions() {
        List<GradeAdjustmentCriterion> criterionSnapshot = List.of(
                new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "c1", "Correctness",
                        new BigDecimal("100"), new BigDecimal("100"), MANUAL, MANUAL,
                        new BigDecimal("60"), Boolean.TRUE, false, true, "NON_DETERMINISTIC", null));
        GradeAdjustment manualCriteria = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 2, PUBLISHED, MANUAL,
                "manual criteria", OTHER_PROFESSOR, NOW, RUN, null, GradeAdjustmentOrigin.MANUAL, null, false,
                Boolean.TRUE, true, criterionSnapshot);
        when(adjustmentRepository.findLatest(ATTEMPT)).thenReturn(Optional.of(manualCriteria));

        recalculate();

        verify(adjustmentRepository, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
        var criterionConflict = savedItem();
        assertThat(criterionConflict.getStatus()).isEqualTo(GradingRecalculationItemEntity.CONFLICT);
        assertThat(criterionConflict.getBaseRevision()).isEqualTo(2);
        assertThat(criterionConflict.getPreviousQuality()).isEqualByComparingTo(MANUAL);
        assertThat(criterionConflict.getNewQuality()).isEqualByComparingTo("76.00");

        // Also DIMENSION manual revision with criteriaRevision=true
        List<GradeAdjustmentCriterion> dimensionSnapshot = List.of(
                new GradeAdjustmentCriterion(GradeAdjustmentKind.DIMENSION, "CORRECTNESS", "CORRECTNESS",
                        new BigDecimal("100"), new BigDecimal("100"), MANUAL, MANUAL,
                        null, null, false, true, "SANDBOX", false));
        GradeAdjustment manualDimension = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 2, PUBLISHED, MANUAL,
                "manual dimensions", OTHER_PROFESSOR, NOW, RUN, null, GradeAdjustmentOrigin.MANUAL, null, false,
                null, true, dimensionSnapshot);
        when(adjustmentRepository.findLatest(ATTEMPT)).thenReturn(Optional.of(manualDimension));

        recalculate();

        verify(adjustmentRepository, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
        assertThat(savedItem().getStatus()).isEqualTo(GradingRecalculationItemEntity.CONFLICT);

        // Resolve KEEP_MANUAL: appends nothing and leaves snapshot untouched
        when(items.findById(new GradingRecalculationItemKey(RECALCULATION, ATTEMPT)))
                .thenReturn(Optional.of(new GradingRecalculationItemEntity(
                        new GradingRecalculationItemKey(RECALCULATION, ATTEMPT),
                        GradingRecalculationItemEntity.CONFLICT, null, 2, MANUAL, new BigDecimal("76.00"))));
        when(headers.findById(RECALCULATION)).thenReturn(Optional.of(new GradingRecalculationEntity(
                RECALCULATION, CHALLENGE, TARGET, PROFESSOR, REASON, 1, NOW)));

        var kept = service.resolve(RECALCULATION, ATTEMPT, GradingRecalculationService.KEEP_MANUAL, PROFESSOR);
        assertThat(kept.getStatus()).isEqualTo(GradingRecalculationItemEntity.RESOLVED);
        assertThat(kept.getResolution()).isEqualTo(GradingRecalculationService.KEEP_MANUAL);
        verify(adjustmentRepository, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());

        // Resolve TAKE_RECALCULATED: appends global RECALCULATION revision while historical snapshot remains immutable
        when(items.findById(new GradingRecalculationItemKey(RECALCULATION, ATTEMPT)))
                .thenReturn(Optional.of(new GradingRecalculationItemEntity(
                        new GradingRecalculationItemKey(RECALCULATION, ATTEMPT),
                        GradingRecalculationItemEntity.CONFLICT, null, 2, MANUAL, new BigDecimal("76.00"))));
        when(adjustmentRepository.nextRevision(ATTEMPT)).thenReturn(3);

        var taken = service.resolve(RECALCULATION, ATTEMPT, GradingRecalculationService.TAKE_RECALCULATED, PROFESSOR);
        assertThat(taken.getStatus()).isEqualTo(GradingRecalculationItemEntity.RESOLVED);
        assertThat(taken.getResolution()).isEqualTo(GradingRecalculationService.TAKE_RECALCULATED);
        GradeAdjustment appended = insertedAdjustment();
        assertThat(appended.gradeRevision()).isEqualTo(3);
        assertThat(appended.origin()).isEqualTo(GradeAdjustmentOrigin.RECALCULATION);
        assertThat(appended.criteriaRevision()).isFalse();
        assertThat(appended.quality()).isEqualByComparingTo("76.00");
        assertThat(manualCriteria.criteria()).hasSize(1);
    }

    @Test
    void resolvingCriteriaConflictWithConcurrentManualRevisionThrowsStale() {
        List<GradeAdjustmentCriterion> criterionSnapshot = List.of(
                new GradeAdjustmentCriterion(GradeAdjustmentKind.CRITERION, "c1", "Correctness",
                        new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("82.00"), new BigDecimal("82.00"),
                        new BigDecimal("60"), Boolean.TRUE, false, true, "NON_DETERMINISTIC", null));
        GradeAdjustment concurrentManual = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 3, MANUAL,
                new BigDecimal("82.00"), "concurrent manual", OTHER_PROFESSOR, NOW, RUN, null,
                GradeAdjustmentOrigin.MANUAL, null, false, Boolean.TRUE, true, criterionSnapshot);
        when(adjustmentRepository.findLatest(ATTEMPT)).thenReturn(Optional.of(concurrentManual));
        when(items.findById(new GradingRecalculationItemKey(RECALCULATION, ATTEMPT)))
                .thenReturn(Optional.of(new GradingRecalculationItemEntity(
                        new GradingRecalculationItemKey(RECALCULATION, ATTEMPT),
                        GradingRecalculationItemEntity.CONFLICT, null, 2, MANUAL, new BigDecimal("76.00"))));
        when(headers.findById(RECALCULATION)).thenReturn(Optional.of(new GradingRecalculationEntity(
                RECALCULATION, CHALLENGE, TARGET, PROFESSOR, REASON, 1, NOW)));

        assertThatThrownBy(() -> service.resolve(
                RECALCULATION, ATTEMPT, GradingRecalculationService.TAKE_RECALCULATED, PROFESSOR))
                .isInstanceOf(GradingRecalculationConflictException.class);
        verify(adjustmentRepository, never()).insert(any());
        verify(events, never()).publishGradeRectified(any());
    }

    private void recalculate() {
        var result = service.recalculate(CHALLENGE, TARGET, REASON, PROFESSOR);
        assertThat(result.header().getStatus()).isEqualTo(GradingRecalculationEntity.COMPLETED);
    }

    private void givenCohortChallenge() {
        when(challenges.findByIdWithType(CHALLENGE)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(CHALLENGE).userCreatorId(PROFESSOR).courseCohortId(COHORT).build()));
    }

    private void teach(String userId, TeachingRole role) {
        when(memberships.teachingMembershipOf(COHORT, userId))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, userId, role)));
    }

    private void givenConflict() {
        var manual = new GradeAdjustment(UUID.randomUUID(), ATTEMPT, 2, PUBLISHED, MANUAL, "manual", OTHER_PROFESSOR,
                NOW, RUN, null, GradeAdjustmentOrigin.MANUAL, null, false);
        when(adjustmentRepository.findLatest(ATTEMPT)).thenReturn(Optional.of(manual));
        var conflict = new GradingRecalculationItemEntity(new GradingRecalculationItemKey(RECALCULATION, ATTEMPT),
                GradingRecalculationItemEntity.CONFLICT, null, 2, MANUAL, new BigDecimal("76.00"));
        when(items.findById(new GradingRecalculationItemKey(RECALCULATION, ATTEMPT))).thenReturn(Optional.of(conflict));
        when(headers.findById(RECALCULATION)).thenReturn(Optional.of(new GradingRecalculationEntity(RECALCULATION,
                CHALLENGE, TARGET, PROFESSOR, REASON, 1, NOW)));
    }

    private GradeAdjustment insertedAdjustment() {
        ArgumentCaptor<GradeAdjustment> captor = ArgumentCaptor.forClass(GradeAdjustment.class);
        verify(adjustmentRepository).insert(captor.capture());
        return captor.getValue();
    }

    private GradingRecalculationItemEntity savedItem() {
        ArgumentCaptor<GradingRecalculationItemEntity> captor = ArgumentCaptor.forClass(GradingRecalculationItemEntity.class);
        verify(items, atLeastOnce()).save(captor.capture());
        return captor.getAllValues().get(captor.getAllValues().size() - 1);
    }

    private String outcomeStatus() {
        return savedItem().getStatus();
    }

    private static GradingPlanRunItemEntity runItem(String item, String score) {
        var entity = mock(GradingPlanRunItemEntity.class);
        when(entity.result()).thenReturn(new GradingPlanItemResult(item, GradingPlanItemResult.State.EVALUATED,
                new BigDecimal(score)));
        return entity;
    }

    /**
     * A deterministic plan whose items are named a, b, c... with the given weights and the same references.
     * @param weights the weight of each item, in order
     * @return the document, with the shared passing threshold
     */
    private static GradingPlanDocument document(String... weights) {
        List<Item> criteria = IntStream.range(0, weights.length).mapToObj(index -> new Item(
                String.valueOf((char) ('a' + index)), GradingPlan.Source.DETERMINISTIC, ReferenceType.DIMENSION,
                "ref-" + (char) ('a' + index), new BigDecimal(weights[index]), 1, null,
                new Configuration("label", "description", Map.of()))).toList();
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVA, PASSING, criteria, List.of());
    }

    private static GradingPlanVersionEntity version(UUID id, GradingPlanDocument document) {
        return new GradingPlanVersionEntity(id, CHALLENGE, 1, content(document), "hash", PROFESSOR, "test");
    }

    private static String content(GradingPlanDocument document) {
        return JSON.writeValueAsString(document);
    }
}
