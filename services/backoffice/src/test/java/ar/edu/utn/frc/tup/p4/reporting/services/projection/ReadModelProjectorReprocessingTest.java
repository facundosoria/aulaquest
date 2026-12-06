package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.ProjectionCheckpoint;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortRosterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProjectionCheckpointRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentChallengeOutcomeRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.StudentRiskRecomputationService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Reprocessing, incremental aggregation, and checkpoint tests for
 * {@link ReadModelProjectorImpl} (10-M2, #305).
 * Validates batch transitions, reprocessing preconditions, safety lag,
 * and checkpoint independence.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for ReadModelProjector reprocessing and batches")
class ReadModelProjectorReprocessingTest {

    private static final OffsetDateTime REFERENCE_NOW =
            OffsetDateTime.of(2026, 10, 3, 16, 0, 0, 0, ZoneOffset.UTC);
    private static final CohortStudentId STUDENT_A =
            new CohortStudentId("course-101", "student-001");
    private static final int BATCH_SIZE = 10;
    private static final long SAFETY_LAG_MS = 1000L;

    @Mock
    private IngestedEventRepository ingestedEventRepository;

    @Mock
    private ProjectionCheckpointRepository projectionCheckpointRepository;

    @Mock
    private StudentActivitySummaryRepository studentActivitySummaryRepository;

    @Mock
    private CohortRosterRepository cohortRosterRepository;

    @Mock
    private ChallengeOutcomeParser challengeOutcomeParser;

    @Mock
    private RosterEnrollmentParser rosterEnrollmentParser;

    @Mock
    private StudentRiskRecomputationService studentRiskRecomputationService;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private StudentChallengeOutcomeRepository studentChallengeOutcomeRepository;

    private ReadModelProjectionProperties properties;
    private ReadModelProjectorImpl projector;
    private ProjectionCheckpoint challengeCheckpoint;
    private ProjectionCheckpoint rosterCheckpoint;

    @BeforeEach
    void setUp() {
        properties = new ReadModelProjectionProperties();
        properties.setSafetyLagMs(SAFETY_LAG_MS);
        properties.setT02RosterEnabled(false);

        projector = new ReadModelProjectorImpl(
                ingestedEventRepository,
                projectionCheckpointRepository,
                studentActivitySummaryRepository,
                cohortRosterRepository,
                challengeOutcomeParser,
                rosterEnrollmentParser,
                studentRiskRecomputationService,
                properties,
                tenantContext,
                new ChallengeSettler(studentChallengeOutcomeRepository)
        );

        challengeCheckpoint = ProjectionCheckpoint.initial(
                ReadModelProjectorImpl.PROJECTOR_NAME);
        rosterCheckpoint = ProjectionCheckpoint.initial(
                ReadModelProjectorImpl.ROSTER_PROJECTOR_NAME);
    }

    @SuppressWarnings("unchecked")
    private StudentActivitySummary captureSavedSummary() {
        final ArgumentCaptor<List<StudentActivitySummary>> captor =
                ArgumentCaptor.forClass(List.class);
        verify(studentActivitySummaryRepository).saveAll(captor.capture());
        assertEquals(1, captor.getValue().size());
        return captor.getValue().get(0);
    }

    private static IngestedEvent buildEvent(
            UUID id, String eventType, OffsetDateTime receivedAt) {
        IngestedEvent event = new IngestedEvent();
        event.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        event.setId(id);
        event.setEventId(id.toString());
        event.setEventType(eventType);
        event.setTopic("challenges.events");
        event.setSourceTeam("T03");
        event.setReceivedAt(receivedAt);
        event.setOccurredAt(receivedAt.minusSeconds(2));
        event.setPayload("{}");
        return event;
    }

    @Test
    @DisplayName("projectChallengeBatch: multiple events for same student aggregate into one summary")
    void projectChallengeBatch_multipleEventsSameStudent_aggregatesCountersAccurately() {
        // GIVEN: 3 events in the batch for student A (pass, pass, fail)
        final UUID id1 = UUID.randomUUID();
        final UUID id2 = UUID.randomUUID();
        final UUID id3 = UUID.randomUUID();
        final IngestedEvent ev1 = buildEvent(id1,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(5));
        final IngestedEvent ev2 = buildEvent(id2,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(4));
        final IngestedEvent ev3 = buildEvent(id3,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(3));

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(challengeCheckpoint));
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                eq(challengeCheckpoint),
                any(OffsetDateTime.class),
                eq(PageRequest.of(0, BATCH_SIZE))))
                .thenReturn(List.of(ev1, ev2, ev3));

        when(challengeOutcomeParser.parse(ev1)).thenReturn(Optional.of(
                new ChallengeOutcome(STUDENT_A.getCourseId(), STUDENT_A.getStudentId(),
                        ChallengeVerdict.APPROVED, REFERENCE_NOW.minusMinutes(5))));
        when(challengeOutcomeParser.parse(ev2)).thenReturn(Optional.of(
                new ChallengeOutcome(STUDENT_A.getCourseId(), STUDENT_A.getStudentId(),
                        ChallengeVerdict.APPROVED, REFERENCE_NOW.minusMinutes(4))));
        when(challengeOutcomeParser.parse(ev3)).thenReturn(Optional.of(
                new ChallengeOutcome(STUDENT_A.getCourseId(), STUDENT_A.getStudentId(),
                        ChallengeVerdict.DISAPPROVED, REFERENCE_NOW.minusMinutes(3))));

        when(studentActivitySummaryRepository.findById(STUDENT_A))
                .thenReturn(Optional.empty());
        when(cohortRosterRepository.existsById(STUDENT_A)).thenReturn(false);

        // WHEN: Batch is projected
        final ProjectionBatchResult result =
                projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Exactly one summary is saved with 3 attempts (2 passed, 1 failed)
        assertEquals(3, result.projectedEvents());
        final StudentActivitySummary saved = captureSavedSummary();
        assertEquals(3, saved.getAttempts());
        assertEquals(2, saved.getPassed());
        assertEquals(1, saved.getFailed());
        assertEquals(REFERENCE_NOW.minusMinutes(3), saved.getLastActivityAt());
    }

    @Test
    @DisplayName("projectChallengeBatch: existing summary with newer lastActivityAt does not regress on older event")
    void projectChallengeBatch_existingSummaryNewerActivity_doesNotRegressOnOlderEvent() {
        // GIVEN: Summary already saved with lastActivityAt = T-1m
        final StudentActivitySummary existing = new StudentActivitySummary();
        existing.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        existing.setCourseId(STUDENT_A.getCourseId());
        existing.setStudentId(STUDENT_A.getStudentId());
        existing.setAttempts(5);
        existing.setPassed(4);
        existing.setFailed(1);
        final OffsetDateTime newerActivity = REFERENCE_NOW.minusMinutes(1);
        existing.setLastActivityAt(newerActivity);

        final UUID id = UUID.randomUUID();
        final IngestedEvent ev = buildEvent(id,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(30));

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(challengeCheckpoint));
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                eq(challengeCheckpoint),
                any(OffsetDateTime.class),
                eq(PageRequest.of(0, BATCH_SIZE))))
                .thenReturn(List.of(ev));

        when(challengeOutcomeParser.parse(ev)).thenReturn(Optional.of(
                new ChallengeOutcome(STUDENT_A.getCourseId(), STUDENT_A.getStudentId(),
                        ChallengeVerdict.APPROVED, REFERENCE_NOW.minusMinutes(30))));
        when(studentActivitySummaryRepository.findById(STUDENT_A))
                .thenReturn(Optional.of(existing));

        // WHEN: Batch is projected
        projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Attempts increment, but lastActivityAt remains T-1m (does not regress)
        final StudentActivitySummary saved = captureSavedSummary();
        assertEquals(6, saved.getAttempts());
        assertEquals(5, saved.getPassed());
        assertEquals(newerActivity, saved.getLastActivityAt());
    }

    @Test
    @DisplayName("projectChallengeBatch: event with null completedAt updates counters without overwriting lastActivityAt")
    void projectChallengeBatch_nullCompletedAt_preservesPriorLastActivityAt() {
        // GIVEN: Pre-existing summary with known lastActivityAt
        final StudentActivitySummary existing = new StudentActivitySummary();
        existing.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        existing.setCourseId(STUDENT_A.getCourseId());
        existing.setStudentId(STUDENT_A.getStudentId());
        existing.setAttempts(2);
        existing.setPassed(2);
        existing.setFailed(0);
        final OffsetDateTime previousActivity = REFERENCE_NOW.minusDays(1);
        existing.setLastActivityAt(previousActivity);

        final UUID id = UUID.randomUUID();
        final IngestedEvent ev = buildEvent(id,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(2));

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(challengeCheckpoint));
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                eq(challengeCheckpoint),
                any(OffsetDateTime.class),
                eq(PageRequest.of(0, BATCH_SIZE))))
                .thenReturn(List.of(ev));

        // Event outcome has null completedAt
        when(challengeOutcomeParser.parse(ev)).thenReturn(Optional.of(
                new ChallengeOutcome(STUDENT_A.getCourseId(), STUDENT_A.getStudentId(),
                        ChallengeVerdict.APPROVED, null)));
        when(studentActivitySummaryRepository.findById(STUDENT_A))
                .thenReturn(Optional.of(existing));

        // WHEN: Batch is projected
        projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Attempts increment, but lastActivityAt remains intact
        final StudentActivitySummary saved = captureSavedSummary();
        assertEquals(3, saved.getAttempts());
        assertEquals(3, saved.getPassed());
        assertEquals(previousActivity, saved.getLastActivityAt());
    }

    @Test
    @DisplayName("projectChallengeBatch: mixed batch with multiple students and courses saves each and reports status")
    void projectChallengeBatch_mixedBatchStudentsAndCourses_savesEachAndReportsChanges() {
        // GIVEN: 3 different students across 2 courses; student1 in course-A is new,
        // student2 in course-A is existing
        final CohortStudentId student1CourseA =
                new CohortStudentId("course-A", "student-1");
        final CohortStudentId student2CourseA =
                new CohortStudentId("course-A", "student-2");
        final CohortStudentId student1CourseB =
                new CohortStudentId("course-B", "student-1");

        final StudentActivitySummary existingStudent2 = new StudentActivitySummary();
        existingStudent2.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        existingStudent2.setCourseId(student2CourseA.getCourseId());
        existingStudent2.setStudentId(student2CourseA.getStudentId());
        existingStudent2.setAttempts(1);
        existingStudent2.setPassed(1);

        final UUID id1 = UUID.randomUUID();
        final UUID id2 = UUID.randomUUID();
        final UUID id3 = UUID.randomUUID();
        final IngestedEvent ev1 = buildEvent(id1, ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(3));
        final IngestedEvent ev2 = buildEvent(id2, ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(2));
        final IngestedEvent ev3 = buildEvent(id3, ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(1));

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(challengeCheckpoint));
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                eq(challengeCheckpoint),
                any(OffsetDateTime.class),
                eq(PageRequest.of(0, BATCH_SIZE))))
                .thenReturn(List.of(ev1, ev2, ev3));

        when(challengeOutcomeParser.parse(ev1)).thenReturn(Optional.of(
                new ChallengeOutcome("course-A", "student-1", ChallengeVerdict.APPROVED, REFERENCE_NOW.minusMinutes(3))));
        when(challengeOutcomeParser.parse(ev2)).thenReturn(Optional.of(
                new ChallengeOutcome("course-A", "student-2", ChallengeVerdict.DISAPPROVED, REFERENCE_NOW.minusMinutes(2))));
        when(challengeOutcomeParser.parse(ev3)).thenReturn(Optional.of(
                new ChallengeOutcome("course-B", "student-1", ChallengeVerdict.APPROVED, REFERENCE_NOW.minusMinutes(1))));

        when(studentActivitySummaryRepository.findById(student1CourseA)).thenReturn(Optional.empty());
        when(studentActivitySummaryRepository.findById(student2CourseA)).thenReturn(Optional.of(existingStudent2));
        when(studentActivitySummaryRepository.findById(student1CourseB)).thenReturn(Optional.empty());

        // WHEN: Batch is projected
        final ProjectionBatchResult result =
                projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Each unique student-course gets saved, and changedStudents accurately marks new vs existing
        final ArgumentCaptor<List<StudentActivitySummary>> savedCaptor = ArgumentCaptor.forClass(List.class);
        verify(studentActivitySummaryRepository).saveAll(savedCaptor.capture());
        assertEquals(List.of(student1CourseA, student2CourseA, student1CourseB),
                savedCaptor.getValue().stream()
                        .map(row -> new CohortStudentId(row.getCourseId(), row.getStudentId()))
                        .toList());
        final Map<CohortStudentId, Boolean> changed = result.changedStudents();
        assertEquals(3, changed.size());
        assertTrue(changed.get(student1CourseA)); // New in batch
        assertFalse(changed.get(student2CourseA)); // Pre-existing
        assertTrue(changed.get(student1CourseB)); // New in batch
    }

    @Test
    @DisplayName("projectChallengeBatch: reprocessing with existing summary duplicates counts because projector is incremental")
    void projectChallengeBatch_reprocessingWithExistingSummary_duplicatesCountsBecauseProjectorIsIncremental() {
        // GIVEN: Checkpoint reset to epoch, but student_activity_summary was NOT cleared
        final StudentActivitySummary existing = new StudentActivitySummary();
        existing.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        existing.setCourseId(STUDENT_A.getCourseId());
        existing.setStudentId(STUDENT_A.getStudentId());
        existing.setAttempts(1);
        existing.setPassed(1);
        existing.setFailed(0);
        existing.setLastActivityAt(REFERENCE_NOW.minusDays(2));

        final UUID id = UUID.randomUUID();
        final IngestedEvent replayedEvent = buildEvent(id,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusDays(2));

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.empty()); // Checkpoint at beginning
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                any(ProjectionCheckpoint.class),
                any(OffsetDateTime.class),
                eq(PageRequest.of(0, BATCH_SIZE))))
                .thenReturn(List.of(replayedEvent));

        when(challengeOutcomeParser.parse(replayedEvent)).thenReturn(Optional.of(
                new ChallengeOutcome(STUDENT_A.getCourseId(), STUDENT_A.getStudentId(),
                        ChallengeVerdict.APPROVED, REFERENCE_NOW.minusDays(2))));
        // Existing summary is returned by repository
        when(studentActivitySummaryRepository.findById(STUDENT_A))
                .thenReturn(Optional.of(existing));

        // WHEN: Batch is re-projected without clearing read model
        projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: The incremental projector accumulates on top, duplicating the count to 2
        // Documenting the operational requirement: read models must be cleared before rewinding
        final StudentActivitySummary saved = captureSavedSummary();
        assertEquals(2, saved.getAttempts());
        assertEquals(2, saved.getPassed());
    }

    @Test
    @DisplayName("projectChallengeBatch: reprocessing with empty summary replays events accurately from beginning")
    void projectChallengeBatch_reprocessingWithEmptySummary_projectsEventsFromBeginning() {
        // GIVEN: Checkpoint reset and student_activity_summary clean (empty)
        final UUID id = UUID.randomUUID();
        final IngestedEvent ev = buildEvent(id,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusDays(2));

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.empty());
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                any(ProjectionCheckpoint.class),
                any(OffsetDateTime.class),
                eq(PageRequest.of(0, BATCH_SIZE))))
                .thenReturn(List.of(ev));

        when(challengeOutcomeParser.parse(ev)).thenReturn(Optional.of(
                new ChallengeOutcome(STUDENT_A.getCourseId(), STUDENT_A.getStudentId(),
                        ChallengeVerdict.APPROVED, REFERENCE_NOW.minusDays(2))));
        when(studentActivitySummaryRepository.findById(STUDENT_A))
                .thenReturn(Optional.empty());
        when(cohortRosterRepository.existsById(STUDENT_A)).thenReturn(true);

        // WHEN: Batch is projected
        final ProjectionBatchResult result =
                projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Replayed event is projected from zero into a clean summary
        assertEquals(1, result.projectedEvents());
        final ArgumentCaptor<ProjectionCheckpoint> checkpointCaptor =
                ArgumentCaptor.forClass(ProjectionCheckpoint.class);
        verify(projectionCheckpointRepository).save(checkpointCaptor.capture());
        assertEquals(id, checkpointCaptor.getValue().getLastEventRowId());
    }

    @Test
    @DisplayName("projectChallengeBatch: database failure on summary save propagates without saving checkpoint")
    void projectChallengeBatch_databaseFailureOnSummarySave_propagatesWithoutSavingCheckpoint() {
        // GIVEN: Event in queue, but database save throws an unexpected exception
        final UUID id = UUID.randomUUID();
        final IngestedEvent ev = buildEvent(id,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(1));

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(challengeCheckpoint));
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                eq(challengeCheckpoint),
                any(OffsetDateTime.class),
                eq(PageRequest.of(0, BATCH_SIZE))))
                .thenReturn(List.of(ev));

        when(challengeOutcomeParser.parse(ev)).thenReturn(Optional.of(
                new ChallengeOutcome(STUDENT_A.getCourseId(), STUDENT_A.getStudentId(),
                        ChallengeVerdict.APPROVED, REFERENCE_NOW.minusMinutes(1))));

        when(studentActivitySummaryRepository.findById(STUDENT_A))
                .thenReturn(Optional.empty());
        when(cohortRosterRepository.existsById(STUDENT_A)).thenReturn(false);
        when(studentActivitySummaryRepository.saveAll(any()))
                .thenThrow(new RuntimeException("Simulated DB connection timeout"));

        // WHEN: Batch execution encounters database failure on summary save
        final Executable action = () -> projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Exception propagates out so Spring rolls back transaction
        assertThrows(RuntimeException.class, action);
        verify(projectionCheckpointRepository, never()).save(any(ProjectionCheckpoint.class));
        assertEquals(new UUID(0L, 0L), challengeCheckpoint.getLastEventRowId());
    }

    @Test
    @DisplayName("projectChallengeBatch: batch execution advances checkpoint to last event")
    void projectChallengeBatch_singleBatch_advancesCheckpointToLastEvent() {
        // GIVEN: 2 events in batch
        final UUID id1 = UUID.randomUUID();
        final UUID id2 = UUID.randomUUID();
        final IngestedEvent ev1 = buildEvent(id1,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(5));
        final IngestedEvent ev2 = buildEvent(id2,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(4));

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(challengeCheckpoint));
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                eq(challengeCheckpoint),
                any(OffsetDateTime.class),
                eq(PageRequest.of(0, BATCH_SIZE))))
                .thenReturn(List.of(ev1, ev2));

        when(challengeOutcomeParser.parse(any())).thenReturn(Optional.empty());

        // WHEN: Batch executes
        final ProjectionBatchResult result =
                projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Checkpoint advances to event 2
        assertEquals(2, result.projectedEvents());
        assertEquals(id2, challengeCheckpoint.getLastEventRowId());
        assertEquals(ev2.getReceivedAt(), challengeCheckpoint.getLastReceivedAt());
        verify(projectionCheckpointRepository).save(challengeCheckpoint);
    }

    @Test
    @DisplayName("projectChallengeBatch: subsequent batch queries events strictly after previous checkpoint position")
    void projectChallengeBatch_subsequentBatch_queriesAfterPreviousCheckpoint() {
        // GIVEN: Checkpoint already positioned at a previous event ID and timestamp
        final UUID previousEventId = UUID.randomUUID();
        final OffsetDateTime previousTimestamp = REFERENCE_NOW.minusMinutes(4);
        challengeCheckpoint.setLastEventRowId(previousEventId);
        challengeCheckpoint.setLastReceivedAt(previousTimestamp);

        final UUID nextEventId = UUID.randomUUID();
        final IngestedEvent nextEvent = buildEvent(nextEventId,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(2));

        final AtomicReference<UUID> queriedFromId = new AtomicReference<>();
        final AtomicReference<OffsetDateTime> queriedFromTimestamp = new AtomicReference<>();

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(challengeCheckpoint));
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                any(ProjectionCheckpoint.class),
                any(OffsetDateTime.class),
                eq(PageRequest.of(0, BATCH_SIZE))))
                .thenAnswer(invocation -> {
                    final ProjectionCheckpoint cp = invocation.getArgument(2);
                    queriedFromId.set(cp.getLastEventRowId());
                    queriedFromTimestamp.set(cp.getLastReceivedAt());
                    return List.of(nextEvent);
                });

        when(challengeOutcomeParser.parse(any())).thenReturn(Optional.empty());

        // WHEN: Subsequent batch executes
        final ProjectionBatchResult result =
                projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Query was executed starting from previous checkpoint position, and position advanced to next event
        assertEquals(previousEventId, queriedFromId.get());
        assertEquals(previousTimestamp, queriedFromTimestamp.get());
        assertEquals(1, result.projectedEvents());
        assertEquals(nextEventId, challengeCheckpoint.getLastEventRowId());
        assertEquals(nextEvent.getReceivedAt(), challengeCheckpoint.getLastReceivedAt());
        verify(projectionCheckpointRepository).save(challengeCheckpoint);
    }

    @Test
    @DisplayName("projectors: challenge and roster maintain independent checkpoints")
    void projectors_challengeAndRoster_maintainIndependentCheckpoints() {
        // GIVEN: Separate events for challenge and roster
        final UUID idChallenge = UUID.randomUUID();
        final UUID idRoster = UUID.randomUUID();
        final IngestedEvent challengeEv = buildEvent(idChallenge,
                ChallengeOutcomeParser.CHALLENGE_COMPLETED, REFERENCE_NOW.minusMinutes(5));
        final IngestedEvent rosterEv = buildEvent(idRoster,
                RosterEnrollmentParser.ROSTER_UPDATED, REFERENCE_NOW.minusMinutes(2));

        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(challengeCheckpoint));
        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.ROSTER_PROJECTOR_NAME))
                .thenReturn(Optional.of(rosterCheckpoint));

        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES), eq(challengeCheckpoint), any(), any()))
                .thenReturn(List.of(challengeEv));
        when(ingestedEventRepository.findProjectableAfter(
                eq(ReadModelProjectorImpl.ROSTER_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.ROSTER_EVENT_TYPES), eq(rosterCheckpoint), any(), any()))
                .thenReturn(List.of(rosterEv));

        when(challengeOutcomeParser.parse(challengeEv)).thenReturn(Optional.empty());
        when(rosterEnrollmentParser.parse(rosterEv)).thenReturn(Optional.empty());

        // WHEN: Both projections run
        projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);
        projector.projectRosterBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Each checkpoint holds its respective row ID and never mutates the other
        assertEquals(idChallenge, challengeCheckpoint.getLastEventRowId());
        assertEquals(idRoster, rosterCheckpoint.getLastEventRowId());
    }

    @Test
    @DisplayName("projectChallengeBatch: safety lag deducts configured milliseconds from current timestamp")
    void projectChallengeBatch_safetyLag_deductsConfiguredDuration() {
        // GIVEN: Safety lag configured to 5000 ms
        properties.setSafetyLagMs(5000L);
        when(projectionCheckpointRepository.lockByProjector(
                ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(challengeCheckpoint));

        final ArgumentCaptor<OffsetDateTime> lagCaptor =
                ArgumentCaptor.forClass(OffsetDateTime.class);
        when(ingestedEventRepository.findProjectableAfter(any(), any(), any(), lagCaptor.capture(), any()))
                .thenReturn(List.of());

        // WHEN: Batch is executed
        projector.projectChallengeBatch(REFERENCE_NOW, BATCH_SIZE);

        // THEN: Query receivedUntil is exactly REFERENCE_NOW - 5 seconds
        final OffsetDateTime capturedUntil = lagCaptor.getValue();
        assertEquals(REFERENCE_NOW.minus(Duration.ofMillis(5000L)), capturedUntil);
    }
}
