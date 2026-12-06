package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.ChallengeOutcomeStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortRoster;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.ProjectionCheckpoint;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeId;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeOutcome;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CohortRosterRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProjectionCheckpointRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentActivitySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentChallengeOutcomeRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeFormatProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.StudentRiskRecomputationService;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ReadModelProjectorImplTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime EPOCH = OffsetDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final CohortStudentId KEY = new CohortStudentId("c-1", "u-1");
    private static final int BATCH = 10;

    @Mock
    private IngestedEventRepository ingestedEventRepository;

    @Mock
    private ProjectionCheckpointRepository projectionCheckpointRepository;

    @Mock
    private StudentActivitySummaryRepository studentActivitySummaryRepository;

    @Mock
    private CohortRosterRepository cohortRosterRepository;

    @Mock
    private StudentRiskRecomputationService studentRiskRecomputationService;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private StudentChallengeOutcomeRepository studentChallengeOutcomeRepository;

    private ReadModelProjectionProperties properties;

    private ReadModelProjectorImpl projector;

    private ProjectionCheckpoint checkpoint;

    private ProjectionCheckpoint rosterCheckpoint;

    @BeforeEach
    void setUp() {
        properties = new ReadModelProjectionProperties();
        properties.setSafetyLagMs(5_000L);
        ObjectMapper objectMapper = new ObjectMapper();
        projector = new ReadModelProjectorImpl(ingestedEventRepository, projectionCheckpointRepository,
                studentActivitySummaryRepository, cohortRosterRepository,
                new ChallengeOutcomeParser(objectMapper, new ChallengeFormatProperties()), new RosterEnrollmentParser(objectMapper),
                studentRiskRecomputationService, properties, tenantContext,
                new ChallengeSettler(studentChallengeOutcomeRepository));
        checkpoint = ProjectionCheckpoint.initial(ReadModelProjectorImpl.PROJECTOR_NAME);
        rosterCheckpoint = ProjectionCheckpoint.initial(ReadModelProjectorImpl.ROSTER_PROJECTOR_NAME);
    }

    private static IngestedEvent event(String eventType, String payload, int minutesAgo) {
        IngestedEvent event = new IngestedEvent();
        event.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        event.setId(UUID.randomUUID());
        event.setEventId("evt-" + minutesAgo);
        event.setEventType(eventType);
        event.setOccurredAt(NOW.minusMinutes(minutesAgo));
        event.setReceivedAt(NOW.minusMinutes(minutesAgo));
        event.setPayload(payload);
        return event;
    }

    private static StudentActivitySummary summary() {
        StudentActivitySummary summary = new StudentActivitySummary();
        summary.setCourseId("c-1");
        summary.setStudentId("u-1");
        summary.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        return summary;
    }

    private static IngestedEvent completed(String status, int minutesAgo) {
        return event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"result\":{\"status\":\"" + status + "\","
                        + "\"completed_at\":\"" + NOW.minusMinutes(minutesAgo) + "\"}}",
                minutesAgo);
    }

    private static IngestedEvent completedWithResources(String status, boolean subtractLive, int minutesAgo) {
        return event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"resources\":{\"subtract_live\":" + subtractLive + "},"
                        + "\"result\":{\"status\":\"" + status + "\",\"completed_at\":\""
                        + NOW.minusMinutes(minutesAgo) + "\"}}",
                minutesAgo);
    }

    private static IngestedEvent enrollment(int minutesAgo) {
        return event(RosterEnrollmentParser.ROSTER_UPDATED,
                "{\"courseId\":\"c-1\",\"studentId\":\"u-1\",\"enrolledAt\":\"2026-09-01T00:00:00Z\"}",
                minutesAgo);
    }

    private void givenChallengeEvents(IngestedEvent... events) {
        when(projectionCheckpointRepository.lockByProjector(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(checkpoint));
        when(ingestedEventRepository.findProjectableAfter(eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                any(), any(), any())).thenReturn(List.of(events));
    }

    private void givenRosterEvents(IngestedEvent... events) {
        when(projectionCheckpointRepository.lockByProjector(ReadModelProjectorImpl.ROSTER_PROJECTOR_NAME))
                .thenReturn(Optional.of(rosterCheckpoint));
        when(ingestedEventRepository.findProjectableAfter(eq(ReadModelProjectorImpl.ROSTER_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.ROSTER_EVENT_TYPES),
                any(), any(), any())).thenReturn(List.of(events));
    }

    @SuppressWarnings("unchecked")
    private StudentActivitySummary savedSummary() {
        ArgumentCaptor<List<StudentActivitySummary>> captor = ArgumentCaptor.forClass(List.class);
        verify(studentActivitySummaryRepository).saveAll(captor.capture());
        return captor.getValue().get(0);
    }

    @Test
    @DisplayName("Nothing new after the checkpoint: no writes and the checkpoint stays")
    void projectChallengeBatch_noNewEvents_returnsEmptyWithoutWrites() {
        // GIVEN
        givenChallengeEvents();

        // WHEN
        ProjectionBatchResult result = projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        assertEquals(ProjectionBatchResult.EMPTY, result);
        verify(projectionCheckpointRepository, never()).save(any());
        verifyNoInteractions(studentActivitySummaryRepository, studentRiskRecomputationService);
    }

    @Test
    @DisplayName("A pass and a failure count once each; the new student is reported, never evaluated in the batch")
    void projectChallengeBatch_newStudentPassAndFailure_countsBothAndReportsItAsNew() {
        // GIVEN
        givenChallengeEvents(completed("APPROVED", 9), completed("DISAPPROVE", 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        ProjectionBatchResult result = projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(2, summary.getAttempts());
        assertEquals(1, summary.getPassed());
        assertEquals(1, summary.getFailed());
        assertEquals(NOW.minusMinutes(3), summary.getLastActivityAt());
        assertEquals(new ProjectionBatchResult(2, Map.of(KEY, true), false), result);
        verifyNoInteractions(studentRiskRecomputationService);
    }

    @Test
    @DisplayName("A completed attempt with resources.subtract_live=true consumes one life")
    void projectChallengeBatch_subtractLiveTrue_countsOneLife() {
        // GIVEN
        givenChallengeEvents(completedWithResources("APPROVED", true, 5));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(1, summary.getLivesExhausted());
        assertEquals(1, summary.getAttempts());
    }

    @Test
    @DisplayName("A completed attempt with resources.subtract_live=false spends no life")
    void projectChallengeBatch_subtractLiveFalse_countsNoLife() {
        // GIVEN
        givenChallengeEvents(completedWithResources("DISAPPROVE", false, 5));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(0, summary.getLivesExhausted());
        assertEquals(1, summary.getFailed());
    }

    @Test
    @DisplayName("Legacy events without resources.subtract_live never consume a life")
    void projectChallengeBatch_missingResources_countsNoLife() {
        // GIVEN: the legacy flow sends no resources object
        givenChallengeEvents(completed("DISAPPROVE", 5));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(0, summary.getLivesExhausted());
    }

    @Test
    @DisplayName("Each spent life adds one, so two attempts consuming lives reach two")
    void projectChallengeBatch_twoLivesSpent_countsTwoLives() {
        // GIVEN
        givenChallengeEvents(completedWithResources("APPROVED", true, 9),
                completedWithResources("DISAPPROVE", true, 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(2, summary.getLivesExhausted());
    }

    @Test
    @DisplayName("An aborted attempt never counts a life, even with subtract_live=true in the payload")
    void projectChallengeBatch_abortedWithSubtractLive_countsNoLife() {
        // GIVEN
        givenChallengeEvents(event(ChallengeOutcomeParser.CHALLENGE_ABORTED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"resources\":{\"subtract_live\":true},"
                        + "\"result\":{\"status\":null,\"completed_at\":\"" + NOW.minusMinutes(2) + "\"}}",
                2));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(0, summary.getLivesExhausted());
        assertEquals(0, summary.getAttempts());
    }

    @Test
    @DisplayName("A student with stored lives keeps them and only adds the newly spent ones")
    void projectChallengeBatch_storedLives_includesStoredAndNew() {
        // GIVEN
        StudentActivitySummary existing = new StudentActivitySummary();
        existing.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        existing.setCourseId(KEY.getCourseId());
        existing.setStudentId(KEY.getStudentId());
        existing.setLivesExhausted(2);
        givenChallengeEvents(completedWithResources("DISAPPROVE", true, 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.of(existing));

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(3, summary.getLivesExhausted());
    }

    @Test
    @DisplayName("A summary with a null lives counter survives a life being spent")
    void countLives_nullCounter_countsOneWithoutFailing() {
        // GIVEN: the field is nullable on the entity, so a partially loaded row can carry null
        StudentActivitySummary existing = new StudentActivitySummary();
        existing.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        existing.setCourseId(KEY.getCourseId());
        existing.setStudentId(KEY.getStudentId());
        existing.setLivesExhausted(null);
        givenChallengeEvents(completedWithResources("APPROVED", true, 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.of(existing));

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(1, summary.getLivesExhausted());
    }

    /** A closed attempt in the engine's camelCase format, with its challenge data. */
    private static IngestedEvent attempt(String challengeId, String type, String status, boolean lastAttempt,
            int minutesAgo) {
        return event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"challenge_id\":\"" + challengeId + "\","
                        + "\"challenge_type\":\"" + type + "\",\"result\":{\"status\":\"" + status + "\","
                        + "\"last_attempt\":" + lastAttempt + ",\"completed_at\":\""
                        + NOW.minusMinutes(minutesAgo) + "\"}}",
                minutesAgo);
    }

    @SuppressWarnings("unchecked")
    private List<StudentChallengeOutcome> savedOutcomes() {
        ArgumentCaptor<Iterable<StudentChallengeOutcome>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(studentChallengeOutcomeRepository).saveAll(captor.capture());
        List<StudentChallengeOutcome> outcomes = new ArrayList<>();
        captor.getValue().forEach(outcomes::add);
        return outcomes;
    }

    @Test
    @DisplayName("Two failures and a pass on one challenge: three attempts, one challenge passed and none failed")
    void projectChallengeBatch_retriesEndingInPass_countsOnePassedChallenge() {
        // GIVEN: 1 attempt plus 2 retries, the third one passes (PRD RF-DES-07)
        givenChallengeEvents(attempt("ch-1", "NORMAL", "DISAPPROVE", false, 9),
                attempt("ch-1", "NORMAL", "DISAPPROVE", false, 6),
                attempt("ch-1", "NORMAL", "APPROVED", true, 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN: the attempt counters stay per attempt, the challenge ones per challenge
        StudentActivitySummary summary = savedSummary();
        assertEquals(3, summary.getAttempts());
        assertEquals(2, summary.getFailed());
        assertEquals(1, summary.getChallengesPassed());
        assertEquals(0, summary.getChallengesFailed());
        List<StudentChallengeOutcome> outcomes = savedOutcomes();
        assertEquals(1, outcomes.size());
        assertEquals(ChallengeOutcomeStatus.APPROVED, outcomes.get(0).getStatus());
        assertEquals(NOW.minusMinutes(3), outcomes.get(0).getDecidedAt());
    }

    @Test
    @DisplayName("A failed last attempt fails the challenge; a failure with attempts left keeps it open")
    void projectChallengeBatch_lastAttemptFailure_failsOnlyThatChallenge() {
        // GIVEN
        givenChallengeEvents(attempt("ch-1", "NORMAL", "DISAPPROVE", true, 9),
                attempt("ch-2", "NORMAL", "DISAPPROVE", false, 6));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(0, summary.getChallengesPassed());
        assertEquals(1, summary.getChallengesFailed());
        List<StudentChallengeOutcome> outcomes = savedOutcomes();
        assertEquals(1, outcomes.size());
        assertEquals("ch-1", outcomes.get(0).getChallengeId());
        assertEquals(ChallengeOutcomeStatus.FAILED, outcomes.get(0).getStatus());
    }

    @Test
    @DisplayName("A pass on a challenge stored as failed moves it from failed to passed")
    void projectChallengeBatch_passAfterStoredFailure_movesTheChallenge() {
        // GIVEN: a previous batch failed ch-1 for good
        StudentActivitySummary existing = new StudentActivitySummary();
        existing.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        existing.setCourseId("c-1");
        existing.setStudentId("u-1");
        existing.setChallengesFailed(1);
        StudentChallengeOutcome stored = new StudentChallengeOutcome("c-1", "u-1", TestOrganizations.ORGANIZATION_ID, "ch-1",
                ChallengeOutcomeStatus.FAILED, NOW.minusDays(2));
        givenChallengeEvents(attempt("ch-1", "NORMAL", "APPROVED", false, 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.of(existing));
        when(studentChallengeOutcomeRepository.findById(new StudentChallengeId("c-1", "u-1", "ch-1")))
                .thenReturn(Optional.of(stored));

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(1, summary.getChallengesPassed());
        assertEquals(0, summary.getChallengesFailed());
        assertEquals(List.of(stored), savedOutcomes());
        assertEquals(ChallengeOutcomeStatus.APPROVED, stored.getStatus());
        assertEquals(NOW.minusMinutes(3), stored.getDecidedAt());
    }

    @Test
    @DisplayName("A challenge already passed is never counted twice")
    void projectChallengeBatch_passOnStoredPass_countsNothingNew() {
        // GIVEN
        StudentActivitySummary existing = new StudentActivitySummary();
        existing.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        existing.setCourseId("c-1");
        existing.setStudentId("u-1");
        existing.setChallengesPassed(1);
        StudentChallengeOutcome stored = new StudentChallengeOutcome("c-1", "u-1", TestOrganizations.ORGANIZATION_ID, "ch-1",
                ChallengeOutcomeStatus.APPROVED, NOW.minusDays(2));
        givenChallengeEvents(attempt("ch-1", "NORMAL", "APPROVED", false, 3),
                attempt("ch-1", "NORMAL", "DISAPPROVE", true, 1));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.of(existing));
        when(studentChallengeOutcomeRepository.findById(new StudentChallengeId("c-1", "u-1", "ch-1")))
                .thenReturn(Optional.of(stored));

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(1, summary.getChallengesPassed());
        assertEquals(0, summary.getChallengesFailed());
        verify(studentChallengeOutcomeRepository, never()).saveAll(any());
        assertEquals(ChallengeOutcomeStatus.APPROVED, stored.getStatus());
    }

    @ParameterizedTest(name = "challengeType {0}")
    @ValueSource(strings = {"LIVES", "LLM"})
    @DisplayName("Challenges without a limit of attempts are activity only, never settled")
    void projectChallengeBatch_unlimitedChallengeType_isNeverSettled(String type) {
        // GIVEN
        givenChallengeEvents(attempt("ch-1", type, "APPROVED", false, 6),
                attempt("ch-2", type, "DISAPPROVE", true, 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(2, summary.getAttempts());
        assertEquals(0, summary.getChallengesPassed());
        assertEquals(0, summary.getChallengesFailed());
        verify(studentChallengeOutcomeRepository, never()).saveAll(any());
        verify(studentChallengeOutcomeRepository, never()).findById(any());
    }

    @Test
    @DisplayName("settlementOf: no challenge id, or one longer than the column, settles nothing")
    void settlementOf_unidentifiableChallenge_isNull() {
        // GIVEN
        ChallengeOutcome withoutId = new ChallengeOutcome("c-1", "u-1", null, "NORMAL", true,
                ChallengeVerdict.APPROVED, NOW, false);
        ChallengeOutcome tooLong = new ChallengeOutcome("c-1", "u-1", "x".repeat(65), "NORMAL", true,
                ChallengeVerdict.APPROVED, NOW, false);
        ChallengeOutcome legacyType = new ChallengeOutcome("c-1", "u-1", "ch-1", null, false,
                ChallengeVerdict.APPROVED, NOW, false);

        // WHEN / THEN: a missing type counts as NORMAL
        assertNull(ChallengeSettler.settlementOf(withoutId));
        assertNull(ChallengeSettler.settlementOf(tooLong));
        assertEquals(ChallengeOutcomeStatus.APPROVED, ChallengeSettler.settlementOf(legacyType));
    }

    @Test
    @DisplayName("A student with a stored summary is reported as already evaluated")
    void projectChallengeBatch_existingSummary_incrementsAndReportsItAsKnown() {
        // GIVEN
        StudentActivitySummary existing = new StudentActivitySummary();
        existing.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        existing.setCourseId("c-1");
        existing.setStudentId("u-1");
        existing.setAttempts(5);
        existing.setPassed(4);
        existing.setFailed(1);
        existing.setLastActivityAt(NOW.minusMinutes(1));
        givenChallengeEvents(completed("APPROVED", 30));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.of(existing));

        // WHEN
        ProjectionBatchResult result = projector.projectChallengeBatch(NOW, BATCH);

        // THEN: counters grow and an older event never moves the activity back
        StudentActivitySummary summary = savedSummary();
        assertEquals(6, summary.getAttempts());
        assertEquals(5, summary.getPassed());
        assertEquals(NOW.minusMinutes(1), summary.getLastActivityAt());
        assertEquals(Map.of(KEY, false), result.changedStudents());
    }

    @Test
    @DisplayName("The checkpoint moves to the last projected event in the same batch")
    void projectChallengeBatch_events_advancesCheckpointToLastEvent() {
        // GIVEN
        IngestedEvent last = completed("APPROVED", 1);
        givenChallengeEvents(completed("APPROVED", 4), last);
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        verify(projectionCheckpointRepository).save(checkpoint);
        assertEquals(last.getReceivedAt(), checkpoint.getLastReceivedAt());
        assertEquals(last.getId(), checkpoint.getLastEventRowId());
    }

    @Test
    @DisplayName("An aborted attempt only updates the last activity")
    void projectChallengeBatch_aborted_updatesActivityWithoutCounting() {
        // GIVEN
        givenChallengeEvents(event(ChallengeOutcomeParser.CHALLENGE_ABORTED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"closure_reason\":\"ABANDONED\","
                        + "\"result\":{\"status\":null,\"completed_at\":\"" + NOW.minusMinutes(2) + "\"}}",
                2));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        StudentActivitySummary summary = savedSummary();
        assertEquals(0, summary.getAttempts());
        assertEquals(0, summary.getFailed());
        assertEquals(NOW.minusMinutes(2), summary.getLastActivityAt());
    }

    @Test
    @DisplayName("Without T02, a student seen in T03 is added to the roster once, as derived")
    void projectChallengeBatch_newStudentWithoutT02_derivesRosterEntryOnce() {
        // GIVEN
        givenChallengeEvents(completed("APPROVED", 9), completed("APPROVED", 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());
        when(cohortRosterRepository.existsById(KEY)).thenReturn(false);

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        ArgumentCaptor<CohortRoster> captor = ArgumentCaptor.forClass(CohortRoster.class);
        verify(cohortRosterRepository, times(1)).existsById(KEY);
        verify(cohortRosterRepository).save(captor.capture());
        assertEquals(ReadModelProjectorImpl.DERIVED_ROSTER_SOURCE, captor.getValue().getSource());
        assertEquals(NOW.minusMinutes(9), captor.getValue().getEnrolledAt());
    }

    @Test
    @DisplayName("A student already in the roster is not added again")
    void projectChallengeBatch_studentAlreadyInRoster_doesNotDerive() {
        // GIVEN
        givenChallengeEvents(completed("APPROVED", 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());
        when(cohortRosterRepository.existsById(KEY)).thenReturn(true);

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        verify(cohortRosterRepository, never()).save(any());
    }

    @Test
    @DisplayName("With T02 enabled the challenges no longer derive roster entries")
    void projectChallengeBatch_t02Enabled_doesNotDerive() {
        // GIVEN
        properties.setT02RosterEnabled(true);
        givenChallengeEvents(completed("APPROVED", 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        verifyNoInteractions(cohortRosterRepository);
    }

    @Test
    @DisplayName("A full batch reports that more events may be waiting")
    void projectChallengeBatch_fullBatch_hasMore() {
        // GIVEN
        givenChallengeEvents(completed("APPROVED", 9), completed("APPROVED", 3));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        ProjectionBatchResult result = projector.projectChallengeBatch(NOW, 2);

        // THEN
        assertTrue(result.hasMore());
    }

    @Test
    @DisplayName("Without a checkpoint row it starts from the beginning, leaving out the safety lag")
    void projectChallengeBatch_noCheckpointRow_startsFromBeginningUpToSafetyLag() {
        // GIVEN
        when(projectionCheckpointRepository.lockByProjector(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.empty());
        when(ingestedEventRepository.findProjectableAfter(any(), any(), any(), any(), any())).thenReturn(List.of());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        verify(ingestedEventRepository).findProjectableAfter(eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                argThat(after -> EPOCH.equals(after.getLastReceivedAt())
                        && new UUID(0L, 0L).equals(after.getLastEventRowId())),
                eq(NOW.minusSeconds(5)), eq(PageRequest.of(0, BATCH)));
    }

    @Test
    @DisplayName("An id longer than the V19 column is skipped but the checkpoint still advances")
    void projectChallengeBatch_idTooLong_skipsEventAndAdvances() {
        // GIVEN
        String longId = "x".repeat(ReadModelProjectorImpl.MAX_ID_LENGTH + 1);
        givenChallengeEvents(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"" + longId + "\",\"id_course\":\"c-1\",\"result\":{\"status\":\"APPROVED\"}}", 2));

        // WHEN
        ProjectionBatchResult result = projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        verifyNoInteractions(studentActivitySummaryRepository);
        verify(projectionCheckpointRepository).save(checkpoint);
        assertEquals(new ProjectionBatchResult(1, Map.of(), false), result);
    }

    @Test
    @DisplayName("An event with a course id longer than the V19 column does not fit")
    void fitsColumns_courseIdTooLong_returnsFalse() {
        // GIVEN
        String longCourseId = "x".repeat(ReadModelProjectorImpl.MAX_ID_LENGTH + 1);
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED, "{}", 1);

        // WHEN / THEN
        assertFalse(ReadModelProjectorImpl.fitsColumns(longCourseId, "u-1", event));
        assertTrue(ReadModelProjectorImpl.fitsColumns("c-1", "u-1", event));
    }

    @Test
    @DisplayName("Unreadable events are skipped without failing the batch")
    void projectChallengeBatch_unreadablePayload_skipsIt() {
        // GIVEN
        givenChallengeEvents(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED, "{ not json", 2));

        // WHEN
        ProjectionBatchResult result = projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        assertFalse(result.hasMore());
        assertTrue(result.changedStudents().isEmpty());
        verify(projectionCheckpointRepository).save(checkpoint);
    }

    @Test
    @DisplayName("A T02 enrollment replaces the derived entry and moves only the roster checkpoint")
    void projectRosterBatch_enrollment_replacesDerivedEntryAndMovesRosterCheckpoint() {
        // GIVEN
        CohortRoster derived = new CohortRoster("c-1", "u-1", TestOrganizations.ORGANIZATION_ID, NOW.minusDays(3),
                ReadModelProjectorImpl.DERIVED_ROSTER_SOURCE);
        IngestedEvent enrolled = enrollment(8);
        givenRosterEvents(enrolled);
        when(cohortRosterRepository.findById(KEY)).thenReturn(Optional.of(derived));

        // WHEN
        ProjectionBatchResult result = projector.projectRosterBatch(NOW, BATCH);

        // THEN
        assertEquals(new ProjectionBatchResult(1, Map.of(), false), result);
        verify(cohortRosterRepository).save(derived);
        assertEquals(ReadModelProjectorImpl.T02_ROSTER_SOURCE, derived.getSource());
        assertEquals(OffsetDateTime.of(2026, 9, 1, 0, 0, 0, 0, ZoneOffset.UTC), derived.getEnrolledAt());
        assertEquals(enrolled.getId(), rosterCheckpoint.getLastEventRowId());
        verify(projectionCheckpointRepository).save(rosterCheckpoint);
        verify(projectionCheckpointRepository, never()).lockByProjector(ReadModelProjectorImpl.PROJECTOR_NAME);
    }

    @Test
    @DisplayName("The roster reads from its own checkpoint, so enrollments received while T02 was off are projected")
    void projectRosterBatch_neverRan_readsFromTheBeginning() {
        // GIVEN
        givenRosterEvents();

        // WHEN
        ProjectionBatchResult result = projector.projectRosterBatch(NOW, BATCH);

        // THEN
        assertEquals(ProjectionBatchResult.EMPTY, result);
        verify(ingestedEventRepository).findProjectableAfter(eq(ReadModelProjectorImpl.ROSTER_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.ROSTER_EVENT_TYPES),
                eq(rosterCheckpoint), eq(NOW.minusSeconds(5)), eq(PageRequest.of(0, BATCH)));
        verify(projectionCheckpointRepository, never()).save(any());
    }

    @Test
    @DisplayName("A full roster batch reports that more events may be waiting")
    void projectRosterBatch_fullBatch_hasMore() {
        // GIVEN
        givenRosterEvents(enrollment(8));
        when(cohortRosterRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        ProjectionBatchResult result = projector.projectRosterBatch(NOW, 1);

        // THEN
        assertTrue(result.hasMore());
    }

    @Test
    @DisplayName("An official STUDENT_ENROLLED event from T02 saves the enrollment in cohort roster")
    void projectRosterBatch_studentEnrolledOfficialEvent_savesCohortRoster() {
        // GIVEN
        IngestedEvent enrolled = event(RosterEnrollmentParser.STUDENT_ENROLLED,
                "{\"courseCohortId\":\"c-1\",\"studentId\":\"u-1\",\"enrolledAt\":\"2026-10-08T11:30:00Z\"}", 6);
        givenRosterEvents(enrolled);
        when(cohortRosterRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        ProjectionBatchResult result = projector.projectRosterBatch(NOW, BATCH);

        // THEN
        assertEquals(new ProjectionBatchResult(1, Map.of(), false), result);
        ArgumentCaptor<CohortRoster> captor = ArgumentCaptor.forClass(CohortRoster.class);
        verify(cohortRosterRepository).save(captor.capture());
        CohortRoster saved = captor.getValue();
        assertEquals("c-1", saved.getCourseId());
        assertEquals("u-1", saved.getStudentId());
        assertEquals(ReadModelProjectorImpl.T02_ROSTER_SOURCE, saved.getSource());
        assertEquals(OffsetDateTime.of(2026, 10, 8, 11, 30, 0, 0, ZoneOffset.UTC), saved.getEnrolledAt());
        assertEquals(enrolled.getId(), rosterCheckpoint.getLastEventRowId());
        verify(projectionCheckpointRepository).save(rosterCheckpoint);
    }

    @Test
    @DisplayName("An official STUDENT_UNENROLLED event deletes from cohort roster and clears activity summary")
    void projectRosterBatch_studentUnenrolledOfficialEvent_deletesFromCohortRoster() {
        // GIVEN
        CohortRoster existing = new CohortRoster("c-1", "u-1", TestOrganizations.ORGANIZATION_ID, NOW.minusDays(5),
                ReadModelProjectorImpl.T02_ROSTER_SOURCE);
        IngestedEvent unenrolled = event(RosterEnrollmentParser.STUDENT_UNENROLLED,
                "{\"courseCohortId\":\"c-1\",\"studentId\":\"u-1\",\"unenrolledAt\":\"2026-10-09T14:45:00Z\"}", 4);
        givenRosterEvents(unenrolled);
        when(cohortRosterRepository.findById(KEY)).thenReturn(Optional.of(existing));

        // WHEN
        ProjectionBatchResult result = projector.projectRosterBatch(NOW, BATCH);

        // THEN
        assertEquals(new ProjectionBatchResult(1, Map.of(), false), result);
        verify(cohortRosterRepository).deleteById(KEY);
        verify(studentActivitySummaryRepository).deleteById(KEY);
        verify(cohortRosterRepository, never()).save(any());
        assertEquals(unenrolled.getId(), rosterCheckpoint.getLastEventRowId());
        verify(projectionCheckpointRepository).save(rosterCheckpoint);
    }

    @Test
    @DisplayName("A STUDENT_UNENROLLED event for a non-existing student does not call deleteById")
    void projectRosterBatch_studentUnenrolledNonExisting_doesNotCallDelete() {
        // GIVEN
        IngestedEvent unenrolled = event(RosterEnrollmentParser.STUDENT_UNENROLLED,
                "{\"courseCohortId\":\"c-1\",\"studentId\":\"u-1\"}", 2);
        givenRosterEvents(unenrolled);
        when(cohortRosterRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        ProjectionBatchResult result = projector.projectRosterBatch(NOW, BATCH);

        // THEN
        assertEquals(new ProjectionBatchResult(1, Map.of(), false), result);
        verify(cohortRosterRepository, never()).deleteById(any());
        verify(studentActivitySummaryRepository, never()).deleteById(any());
        verify(cohortRosterRepository, never()).save(any());
        assertEquals(unenrolled.getId(), rosterCheckpoint.getLastEventRowId());
        verify(projectionCheckpointRepository).save(rosterCheckpoint);
    }

    @Test
    @DisplayName("An outdated STUDENT_UNENROLLED event before current enrollment is skipped without deleting")
    void projectRosterBatch_outdatedUnenrolledEvent_skipsDelete() {
        // GIVEN
        CohortRoster existing = new CohortRoster("c-1", "u-1", TestOrganizations.ORGANIZATION_ID, NOW.minusMinutes(5),
                ReadModelProjectorImpl.T02_ROSTER_SOURCE);
        IngestedEvent outdatedUnenroll = event(RosterEnrollmentParser.STUDENT_UNENROLLED,
                "{\"courseCohortId\":\"c-1\",\"studentId\":\"u-1\",\"unenrolledAt\":\""
                        + NOW.minusMinutes(20) + "\"}", 4);
        givenRosterEvents(outdatedUnenroll);
        when(cohortRosterRepository.findById(KEY)).thenReturn(Optional.of(existing));

        // WHEN
        ProjectionBatchResult result = projector.projectRosterBatch(NOW, BATCH);

        // THEN
        assertEquals(new ProjectionBatchResult(1, Map.of(), false), result);
        verify(cohortRosterRepository, never()).deleteById(any());
        verify(studentActivitySummaryRepository, never()).deleteById(any());
        assertEquals(outdatedUnenroll.getId(), rosterCheckpoint.getLastEventRowId());
        verify(projectionCheckpointRepository).save(rosterCheckpoint);
    }

    @Test
    @DisplayName("An outdated STUDENT_ENROLLED event before current enrollment is skipped without saving")
    void projectRosterBatch_outdatedEnrolledEvent_skipsSave() {
        // GIVEN
        CohortRoster existing = new CohortRoster("c-1", "u-1", TestOrganizations.ORGANIZATION_ID, NOW.minusMinutes(5),
                ReadModelProjectorImpl.T02_ROSTER_SOURCE);
        IngestedEvent outdatedEnroll = event(RosterEnrollmentParser.STUDENT_ENROLLED,
                "{\"courseCohortId\":\"c-1\",\"studentId\":\"u-1\",\"enrolledAt\":\""
                        + NOW.minusMinutes(20) + "\"}", 4);
        givenRosterEvents(outdatedEnroll);
        when(cohortRosterRepository.findById(KEY)).thenReturn(Optional.of(existing));

        // WHEN
        ProjectionBatchResult result = projector.projectRosterBatch(NOW, BATCH);

        // THEN
        assertEquals(new ProjectionBatchResult(1, Map.of(), false), result);
        verify(cohortRosterRepository, never()).save(any());
        assertEquals(outdatedEnroll.getId(), rosterCheckpoint.getLastEventRowId());
        verify(projectionCheckpointRepository).save(rosterCheckpoint);
    }

    @Test
    @DisplayName("A student's risk is recomputed under the challenge checkpoint lock, flagged as first evaluation")
    void recomputeStudentRisk_newStudent_locksAndPassesFirstEvaluation() {
        // GIVEN
        when(projectionCheckpointRepository.lockByProjector(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(checkpoint));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.of(summary()));

        // WHEN
        projector.recomputeStudentRisk(KEY, true, NOW);

        // THEN
        verify(studentRiskRecomputationService).recomputeStudentRisk("c-1", "u-1", NOW, true);
    }

    @Test
    @DisplayName("A course's risk is recomputed under the challenge checkpoint lock")
    void recomputeCourseRisk_course_locksAndDelegates() {
        // GIVEN
        when(projectionCheckpointRepository.lockByProjector(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(checkpoint));
        when(studentActivitySummaryRepository.findDistinctOrganizationIdsByCourseId("c-1"))
                .thenReturn(List.of(TestOrganizations.ORGANIZATION_ID));

        // WHEN
        projector.recomputeCourseRisk("c-1", NOW);

        // THEN
        verify(studentRiskRecomputationService).recomputeCourseRisk("c-1", NOW);
    }

    @Test
    @DisplayName("Courses come from both the activity summaries and the roster, once each and sorted")
    void coursesWithReadModel_summariesAndRoster_returnsSortedUnion() {
        // GIVEN
        when(studentActivitySummaryRepository.findDistinctCourseIds()).thenReturn(List.of("c-2", "c-1"));
        when(cohortRosterRepository.findDistinctCourseIds()).thenReturn(List.of("c-3", "c-1"));

        // WHEN
        List<String> courses = projector.coursesWithReadModel();

        // THEN
        assertEquals(List.of("c-1", "c-2", "c-3"), courses);
    }

    @Test
    @DisplayName("A challenge batch applies the platform scope before reading the read model")
    void projectChallengeBatch_anyBatch_appliesPlatformScopeFirst() {
        // GIVEN
        givenChallengeEvents(completed("APPROVED", 10));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectChallengeBatch(NOW, BATCH);

        // THEN
        InOrder order = inOrder(tenantContext, projectionCheckpointRepository, studentActivitySummaryRepository);
        order.verify(tenantContext).applySystemScope();
        order.verify(projectionCheckpointRepository).lockByProjector(ReadModelProjectorImpl.PROJECTOR_NAME);
        order.verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        order.verify(studentActivitySummaryRepository).findById(KEY);
    }

    @Test
    @DisplayName("A roster batch applies the platform scope before reading or writing the roster")
    void projectRosterBatch_anyBatch_appliesPlatformScopeFirst() {
        // GIVEN
        givenRosterEvents(enrollment(10));
        when(cohortRosterRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        projector.projectRosterBatch(NOW, BATCH);

        // THEN
        InOrder order = inOrder(tenantContext, cohortRosterRepository);
        order.verify(tenantContext).applySystemScope();
        order.verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        order.verify(cohortRosterRepository).findById(KEY);
        order.verify(cohortRosterRepository).save(any(CohortRoster.class));
    }

    @Test
    @DisplayName("A student's risk is recomputed under the platform scope")
    void recomputeStudentRisk_anyStudent_appliesPlatformScopeFirst() {
        // GIVEN
        when(projectionCheckpointRepository.lockByProjector(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(checkpoint));
        when(studentActivitySummaryRepository.findById(KEY)).thenReturn(Optional.of(summary()));

        // WHEN
        projector.recomputeStudentRisk(KEY, false, NOW);

        // THEN
        InOrder order = inOrder(tenantContext, studentRiskRecomputationService);
        order.verify(tenantContext).applySystemScope();
        order.verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        order.verify(studentRiskRecomputationService).recomputeStudentRisk("c-1", "u-1", NOW, false);
    }

    @Test
    @DisplayName("A course's risk is recomputed under the platform scope")
    void recomputeCourseRisk_anyCourse_appliesPlatformScopeFirst() {
        // GIVEN
        when(projectionCheckpointRepository.lockByProjector(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(checkpoint));
        when(studentActivitySummaryRepository.findDistinctOrganizationIdsByCourseId("c-1"))
                .thenReturn(List.of(TestOrganizations.ORGANIZATION_ID));

        // WHEN
        projector.recomputeCourseRisk("c-1", NOW);

        // THEN
        InOrder order = inOrder(tenantContext, studentRiskRecomputationService);
        order.verify(tenantContext).applySystemScope();
        order.verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        order.verify(studentRiskRecomputationService).recomputeCourseRisk("c-1", NOW);
    }

    @Test
    @DisplayName("The courses of the read model are listed under the platform scope")
    void coursesWithReadModel_anyCourse_appliesPlatformScopeFirst() {
        // GIVEN
        when(studentActivitySummaryRepository.findDistinctCourseIds()).thenReturn(List.of("c-1"));
        when(cohortRosterRepository.findDistinctCourseIds()).thenReturn(List.of());

        // WHEN
        projector.coursesWithReadModel();

        // THEN
        InOrder order = inOrder(tenantContext, studentActivitySummaryRepository);
        order.verify(tenantContext).applySystemScope();
        order.verify(studentActivitySummaryRepository).findDistinctCourseIds();
    }

    @Test
    @DisplayName("Reading the oldest waiting event needs no scope: it touches no table with RLS")
    void oldestUnprojectedEvent_anyTheme_appliesNoScope() {
        // GIVEN
        when(projectionCheckpointRepository.findById(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(checkpoint));
        when(ingestedEventRepository.findProjectableAfter(any(), any(), any(), any(), any())).thenReturn(List.of());

        // WHEN
        projector.oldestUnprojectedEvent("T03", NOW);

        // THEN
        verifyNoInteractions(tenantContext);
    }

    @Test
    @DisplayName("Skipping moves the projection past exactly its next event")
    void skipNextEvent_eventWaiting_movesCheckpointPastIt() {
        // GIVEN
        IngestedEvent failing = completed("APPROVED", 4);
        givenChallengeEvents(failing);

        // WHEN
        Optional<String> skipped = projector.skipNextEvent(ReadModelProjectorImpl.PROJECTOR_NAME, NOW);

        // THEN
        assertEquals(Optional.of("evt-4"), skipped);
        verify(ingestedEventRepository).findProjectableAfter(eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                eq(checkpoint), eq(NOW.minusSeconds(5)), eq(PageRequest.of(0, 1)));
        assertEquals(failing.getId(), checkpoint.getLastEventRowId());
        verify(projectionCheckpointRepository).save(checkpoint);
        verifyNoInteractions(studentActivitySummaryRepository);
    }

    @Test
    @DisplayName("Skipping with nothing waiting leaves the checkpoint as it is")
    void skipNextEvent_nothingWaiting_returnsEmpty() {
        // GIVEN
        givenRosterEvents();

        // WHEN
        Optional<String> skipped = projector.skipNextEvent(ReadModelProjectorImpl.ROSTER_PROJECTOR_NAME, NOW);

        // THEN
        assertTrue(skipped.isEmpty());
        verify(projectionCheckpointRepository, never()).save(any());
    }

    @Test
    @DisplayName("An unknown projection name is rejected before touching any checkpoint")
    void skipNextEvent_unknownProjector_throws() {
        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> projector.skipNextEvent("unknown", NOW));
        verifyNoInteractions(projectionCheckpointRepository, ingestedEventRepository);
    }

    @Test
    @DisplayName("A T03 event waiting after the checkpoint dates how far behind the read model is")
    void oldestUnprojectedEvent_t03EventWaiting_returnsItsReceivedAt() {
        // GIVEN
        IngestedEvent waiting = completed("APPROVED", 20);
        when(projectionCheckpointRepository.findById(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(checkpoint));
        when(ingestedEventRepository.findProjectableAfter(any(), any(), any(), any(), any()))
                .thenReturn(List.of(waiting));

        // WHEN
        Optional<OffsetDateTime> oldest = projector.oldestUnprojectedEvent("T03", NOW);

        // THEN
        assertEquals(Optional.of(NOW.minusMinutes(20)), oldest);
        verify(ingestedEventRepository).findProjectableAfter(eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                eq(checkpoint), eq(NOW), eq(PageRequest.of(0, 1)));
        verify(projectionCheckpointRepository, never()).lockByProjector(any());
    }

    @Test
    @DisplayName("A projection that caught up has nothing waiting")
    void oldestUnprojectedEvent_caughtUp_isEmpty() {
        // GIVEN
        when(projectionCheckpointRepository.findById(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(checkpoint));
        when(ingestedEventRepository.findProjectableAfter(any(), any(), any(), any(), any())).thenReturn(List.of());

        // WHEN
        Optional<OffsetDateTime> oldest = projector.oldestUnprojectedEvent("T03", NOW);

        // THEN
        assertTrue(oldest.isEmpty());
    }

    @Test
    @DisplayName("Without a checkpoint row every ingested event counts as waiting")
    void oldestUnprojectedEvent_noCheckpointRow_readsFromTheBeginning() {
        // GIVEN
        when(projectionCheckpointRepository.findById(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.empty());
        when(ingestedEventRepository.findProjectableAfter(any(), any(), any(), any(), any())).thenReturn(List.of());

        // WHEN
        projector.oldestUnprojectedEvent("T03", NOW);

        // THEN
        verify(ingestedEventRepository).findProjectableAfter(eq(ReadModelProjectorImpl.CHALLENGE_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.CHALLENGE_EVENT_TYPES),
                argThat(from -> EPOCH.isEqual(from.getLastReceivedAt())), eq(NOW), eq(PageRequest.of(0, 1)));
    }

    @Test
    @DisplayName("With the T02 roster on, a waiting enrollment is read from the roster checkpoint")
    void oldestUnprojectedEvent_t02RosterEnabled_readsRosterProjection() {
        // GIVEN
        properties.setT02RosterEnabled(true);
        when(projectionCheckpointRepository.findById(ReadModelProjectorImpl.ROSTER_PROJECTOR_NAME))
                .thenReturn(Optional.of(rosterCheckpoint));
        when(ingestedEventRepository.findProjectableAfter(any(), any(), any(), any(), any()))
                .thenReturn(List.of(enrollment(7)));

        // WHEN
        Optional<OffsetDateTime> oldest = projector.oldestUnprojectedEvent("T02", NOW);

        // THEN
        assertEquals(Optional.of(NOW.minusMinutes(7)), oldest);
        verify(ingestedEventRepository).findProjectableAfter(eq(ReadModelProjectorImpl.ROSTER_SOURCE_TEAM),
                eq(ReadModelProjectorImpl.ROSTER_EVENT_TYPES),
                eq(rosterCheckpoint), eq(NOW), eq(PageRequest.of(0, 1)));
    }

    @Test
    @DisplayName("With the T02 roster off, T02 does not feed the read model and nothing is read")
    void oldestUnprojectedEvent_t02RosterDisabled_isEmptyWithoutReads() {
        // GIVEN
        properties.setT02RosterEnabled(false);

        // WHEN
        Optional<OffsetDateTime> oldest = projector.oldestUnprojectedEvent("T02", NOW);

        // THEN
        assertTrue(oldest.isEmpty());
        verifyNoInteractions(projectionCheckpointRepository, ingestedEventRepository);
    }

    @Test
    @DisplayName("A theme that no projection reads has nothing waiting")
    void oldestUnprojectedEvent_themeNotProjected_isEmptyWithoutReads() {
        // GIVEN
        String themeWithoutProjection = "T08";

        // WHEN
        Optional<OffsetDateTime> oldest = projector.oldestUnprojectedEvent(themeWithoutProjection, NOW);

        // THEN
        assertTrue(oldest.isEmpty());
        verifyNoInteractions(projectionCheckpointRepository, ingestedEventRepository);
    }

    @Test
    @DisplayName("A theme declared in lower case matches its projection")
    void oldestUnprojectedEvent_lowerCaseTheme_matchesItsProjection() {
        // GIVEN
        when(projectionCheckpointRepository.findById(ReadModelProjectorImpl.PROJECTOR_NAME))
                .thenReturn(Optional.of(checkpoint));
        when(ingestedEventRepository.findProjectableAfter(any(), any(), any(), any(), any()))
                .thenReturn(List.of(completed("APPROVED", 3)));

        // WHEN
        Optional<OffsetDateTime> oldest = projector.oldestUnprojectedEvent("t03", NOW);

        // THEN
        assertEquals(Optional.of(NOW.minusMinutes(3)), oldest);
    }

    @Test
    @DisplayName("With the T02 roster off, only T03 feeds the read model")
    void sourceTeams_rosterDisabled_isOnlyT03() {
        // GIVEN
        properties.setT02RosterEnabled(false);

        // WHEN
        List<String> sources = projector.sourceTeams();

        // THEN
        assertEquals(List.of("T03"), sources);
    }

    @Test
    @DisplayName("With the T02 roster on, T03 and T02 feed the read model")
    void sourceTeams_rosterEnabled_isT03AndT02() {
        // GIVEN
        properties.setT02RosterEnabled(true);

        // WHEN
        List<String> sources = projector.sourceTeams();

        // THEN
        assertEquals(List.of("T03", "T02"), sources);
    }

    @Test
    @DisplayName("Each projection reads only its own team")
    void sourceTeams_projection_isItsTeam() {
        // WHEN & THEN
        assertEquals(Map.of(ReadModelProjectorImpl.PROJECTOR_NAME, "T03",
                ReadModelProjectorImpl.ROSTER_PROJECTOR_NAME, "T02"), ReadModelProjectorImpl.SOURCE_TEAMS);
    }

    @Test
    @DisplayName("Skipping an event of the roster projection reads only T02 events")
    void skipNextEvent_rosterProjection_readsT02() {
        // GIVEN
        when(ingestedEventRepository.findProjectableAfter(any(), any(), any(), any(), any())).thenReturn(List.of());

        // WHEN
        projector.skipNextEvent(ReadModelProjectorImpl.ROSTER_PROJECTOR_NAME, NOW);

        // THEN
        verify(ingestedEventRepository).findProjectableAfter(eq("T02"),
                eq(ReadModelProjectorImpl.ROSTER_EVENT_TYPES), any(), any(), any());
    }

    @Test
    @DisplayName("countVerdict: NONE leaves the counters unchanged (activity only)")
    void countVerdict_none_leavesCountersUnchanged() {
        // GIVEN
        StudentActivitySummary summary = new StudentActivitySummary();
        summary.setOrganizationId(TestOrganizations.ORGANIZATION_ID);

        // WHEN
        ReadModelProjectorImpl.countVerdict(summary, ChallengeVerdict.NONE);

        // THEN
        assertEquals(0, summary.getAttempts());
        assertEquals(0, summary.getPassed());
        assertEquals(0, summary.getFailed());
    }

    @Test
    @DisplayName("countVerdict: APPROVED adds one attempt and one pass")
    void countVerdict_approved_incrementsAttemptsAndPassed() {
        // GIVEN
        StudentActivitySummary summary = new StudentActivitySummary();
        summary.setOrganizationId(TestOrganizations.ORGANIZATION_ID);

        // WHEN
        ReadModelProjectorImpl.countVerdict(summary, ChallengeVerdict.APPROVED);

        // THEN
        assertEquals(1, summary.getAttempts());
        assertEquals(1, summary.getPassed());
        assertEquals(0, summary.getFailed());
    }

    @Test
    @DisplayName("countVerdict: DISAPPROVED adds one attempt and one failure")
    void countVerdict_disapproved_incrementsAttemptsAndFailed() {
        // GIVEN
        StudentActivitySummary summary = new StudentActivitySummary();
        summary.setOrganizationId(TestOrganizations.ORGANIZATION_ID);

        // WHEN
        ReadModelProjectorImpl.countVerdict(summary, ChallengeVerdict.DISAPPROVED);

        // THEN
        assertEquals(1, summary.getAttempts());
        assertEquals(0, summary.getPassed());
        assertEquals(1, summary.getFailed());
    }

    @Test
    @DisplayName("eventTypesOf: an unknown projection is rejected")
    void eventTypesOf_unknownProjector_throwsIllegalArgument() {
        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> ReadModelProjectorImpl.eventTypesOf("nope"));
    }

    private static IngestedEvent approvedAttempt(UUID organizationId, String courseId, String studentId,
            String challengeId, int minutesAgo) {
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"" + studentId + "\",\"id_course\":\"" + courseId + "\",\"challenge_id\":\""
                        + challengeId + "\",\"challenge_type\":\"NORMAL\",\"result\":{\"status\":\"APPROVED\","
                        + "\"last_attempt\":true,\"completed_at\":\"" + NOW.minusMinutes(minutesAgo) + "\"}}",
                minutesAgo);
        event.setOrganizationId(organizationId);
        return event;
    }

    @Test
    @DisplayName("Interleaved organizations: each tenant is scoped once per group and saved in one batch")
    void projectChallengeBatch_interleavedOrganizations_scopesAndSavesPerOrganizationGroup() {
        // GIVEN: events A, B, A with a different student each, so A has two rows and B one
        UUID orgA = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        givenChallengeEvents(approvedAttempt(orgA, "c-1", "u-1", "ch-1", 5),
                approvedAttempt(orgB, "c-2", "u-2", "ch-2", 4),
                approvedAttempt(orgA, "c-1", "u-3", "ch-3", 3));
        List<Object> log = new ArrayList<>();
        doAnswer(invocation -> log.add(invocation.getArgument(0))).when(tenantContext).apply(any());
        when(studentChallengeOutcomeRepository.saveAll(any())).thenAnswer(invocation -> {
            log.add("outcomes:" + ((Collection<?>) invocation.getArgument(0)).size());
            return List.of();
        });
        when(studentActivitySummaryRepository.saveAll(any())).thenAnswer(invocation -> {
            log.add("summaries:" + ((List<?>) invocation.getArgument(0)).size());
            return List.of();
        });

        // WHEN
        ProjectionBatchResult result = projector.projectChallengeBatch(NOW, BATCH);

        // THEN: the per-event scopes come first, then one scope per organization before each of its saves
        assertEquals(3, result.projectedEvents());
        ReportScope scopeA = ReportScope.forOrganization(orgA);
        ReportScope scopeB = ReportScope.forOrganization(orgB);
        List<Object> writePhase = log.subList(log.indexOf("outcomes:2") - 1, log.size());
        assertEquals(List.of(scopeA, "outcomes:2", scopeB, "outcomes:1", scopeA, "summaries:2", scopeB,
                "summaries:1"), writePhase);
        verify(studentChallengeOutcomeRepository, times(2)).saveAll(any());
        verify(studentActivitySummaryRepository, times(2)).saveAll(any());
    }
}
