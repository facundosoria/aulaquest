package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.ChallengeOutcomeStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeId;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentChallengeOutcome;
import ar.edu.utn.frc.tup.p4.reporting.repositories.StudentChallengeOutcomeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Settlement of the challenges of the read model (V30), without JPA: the
 * repository is a mock and the batch map is the one the projector passes.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ChallengeSettlerTest {

    private static final OffsetDateTime CLOSED_AT = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);

    private static final StudentChallengeId KEY = new StudentChallengeId("c-1", "u-1", "ch-1");

    @Mock
    private StudentChallengeOutcomeRepository studentChallengeOutcomeRepository;

    @InjectMocks
    private ChallengeSettler settler;

    private StudentActivitySummary summary;

    private Map<StudentChallengeId, StudentChallengeOutcome> settled;

    @BeforeEach
    void setUp() {
        summary = new StudentActivitySummary();
        summary.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        summary.setCourseId("c-1");
        summary.setStudentId("u-1");
        settled = new LinkedHashMap<>();
    }

    private static ChallengeOutcome attempt(String challengeId, String type, ChallengeVerdict verdict,
            boolean lastAttempt) {
        return new ChallengeOutcome("c-1", "u-1", challengeId, type, lastAttempt, verdict, CLOSED_AT, false);
    }

    @Test
    @DisplayName("settle - a pass on a new challenge stores it as approved and counts it")
    void settle_passOnNewChallenge_storesApprovedAndCountsIt() {
        // GIVEN
        when(studentChallengeOutcomeRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        settler.settle(attempt("ch-1", "NORMAL", ChallengeVerdict.APPROVED, false), summary, settled);

        // THEN
        assertEquals(1, summary.getChallengesPassed());
        assertEquals(0, summary.getChallengesFailed());
        StudentChallengeOutcome outcome = settled.get(KEY);
        assertEquals(ChallengeOutcomeStatus.APPROVED, outcome.getStatus());
        assertEquals(CLOSED_AT, outcome.getDecidedAt());
    }

    @Test
    @DisplayName("settle - a failed last attempt stores the challenge as failed and counts it")
    void settle_failedLastAttempt_storesFailedAndCountsIt() {
        // GIVEN
        when(studentChallengeOutcomeRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        settler.settle(attempt("ch-1", "NORMAL", ChallengeVerdict.DISAPPROVED, true), summary, settled);

        // THEN
        assertEquals(0, summary.getChallengesPassed());
        assertEquals(1, summary.getChallengesFailed());
        assertEquals(ChallengeOutcomeStatus.FAILED, settled.get(KEY).getStatus());
    }

    @Test
    @DisplayName("settle - a failure with attempts left keeps the challenge open, without reading the store")
    void settle_failureWithAttemptsLeft_keepsChallengeOpen() {
        // GIVEN / WHEN
        settler.settle(attempt("ch-1", "NORMAL", ChallengeVerdict.DISAPPROVED, false), summary, settled);

        // THEN
        assertEquals(0, summary.getChallengesPassed());
        assertEquals(0, summary.getChallengesFailed());
        assertTrue(settled.isEmpty());
        verify(studentChallengeOutcomeRepository, never()).findById(any());
    }

    @Test
    @DisplayName("settle - a pass on a challenge stored as failed moves it to approved")
    void settle_passOnStoredFailure_movesItToApproved() {
        // GIVEN: a previous batch failed ch-1 for good
        summary.setChallengesFailed(1);
        StudentChallengeOutcome stored = new StudentChallengeOutcome("c-1", "u-1", TestOrganizations.ORGANIZATION_ID, "ch-1",
                ChallengeOutcomeStatus.FAILED, CLOSED_AT.minusDays(2));
        when(studentChallengeOutcomeRepository.findById(KEY)).thenReturn(Optional.of(stored));

        // WHEN
        settler.settle(attempt("ch-1", "NORMAL", ChallengeVerdict.APPROVED, false), summary, settled);

        // THEN
        assertEquals(1, summary.getChallengesPassed());
        assertEquals(0, summary.getChallengesFailed());
        assertSame(stored, settled.get(KEY));
        assertEquals(ChallengeOutcomeStatus.APPROVED, stored.getStatus());
        assertEquals(CLOSED_AT, stored.getDecidedAt());
    }

    @ParameterizedTest(name = "{0} last attempt {1}")
    @CsvSource({"APPROVED, false", "DISAPPROVED, true"})
    @DisplayName("settle - a challenge already approved never changes nor counts again")
    void settle_anyAttemptOnStoredPass_changesNothing(ChallengeVerdict verdict, boolean lastAttempt) {
        // GIVEN
        summary.setChallengesPassed(1);
        StudentChallengeOutcome stored = new StudentChallengeOutcome("c-1", "u-1", TestOrganizations.ORGANIZATION_ID, "ch-1",
                ChallengeOutcomeStatus.APPROVED, CLOSED_AT.minusDays(2));
        when(studentChallengeOutcomeRepository.findById(KEY)).thenReturn(Optional.of(stored));

        // WHEN
        settler.settle(attempt("ch-1", "NORMAL", verdict, lastAttempt), summary, settled);

        // THEN
        assertEquals(1, summary.getChallengesPassed());
        assertEquals(0, summary.getChallengesFailed());
        assertTrue(settled.isEmpty());
        assertEquals(ChallengeOutcomeStatus.APPROVED, stored.getStatus());
    }

    @Test
    @DisplayName("settle - within a batch the second attempt reads the batch, not the store")
    void settle_twoAttemptsInOneBatch_readsTheStoreOnce() {
        // GIVEN: the challenge fails for good and then passes in the same batch
        when(studentChallengeOutcomeRepository.findById(KEY)).thenReturn(Optional.empty());

        // WHEN
        settler.settle(attempt("ch-1", "NORMAL", ChallengeVerdict.DISAPPROVED, true), summary, settled);
        settler.settle(attempt("ch-1", "NORMAL", ChallengeVerdict.APPROVED, false), summary, settled);

        // THEN
        assertEquals(1, summary.getChallengesPassed());
        assertEquals(0, summary.getChallengesFailed());
        assertEquals(ChallengeOutcomeStatus.APPROVED, settled.get(KEY).getStatus());
        verify(studentChallengeOutcomeRepository, times(1)).findById(KEY);
    }

    @Test
    @DisplayName("save - stores every outcome the batch touched")
    void save_batchOutcomes_savesThemAll() {
        // GIVEN
        StudentChallengeOutcome outcome = new StudentChallengeOutcome("c-1", "u-1", TestOrganizations.ORGANIZATION_ID, "ch-1",
                ChallengeOutcomeStatus.APPROVED, CLOSED_AT);
        settled.put(KEY, outcome);

        // WHEN
        settler.save(settled);

        // THEN
        verify(studentChallengeOutcomeRepository).saveAll(settled.values());
    }

    @ParameterizedTest(name = "challengeType {0}")
    @ValueSource(strings = {"LIVES", "LLM"})
    @DisplayName("settlementOf - challenges without a limit of attempts never settle")
    void settlementOf_unlimitedType_isNull(String type) {
        // GIVEN / WHEN / THEN
        assertNull(ChallengeSettler.settlementOf(attempt("ch-1", type, ChallengeVerdict.APPROVED, true)));
        assertNull(ChallengeSettler.settlementOf(attempt("ch-1", type, ChallengeVerdict.DISAPPROVED, true)));
    }

    @Test
    @DisplayName("settlementOf - a missing type counts as NORMAL; no id, a long id or no verdict settle nothing")
    void settlementOf_edgeCases_followTheRule() {
        // GIVEN / WHEN / THEN
        assertEquals(ChallengeOutcomeStatus.APPROVED,
                ChallengeSettler.settlementOf(attempt("ch-1", null, ChallengeVerdict.APPROVED, false)));
        assertEquals(ChallengeOutcomeStatus.FAILED,
                ChallengeSettler.settlementOf(attempt("ch-1", null, ChallengeVerdict.DISAPPROVED, true)));
        assertNull(ChallengeSettler.settlementOf(attempt(null, "NORMAL", ChallengeVerdict.APPROVED, true)));
        assertNull(ChallengeSettler.settlementOf(attempt("x".repeat(65), "NORMAL", ChallengeVerdict.APPROVED, true)));
        assertNull(ChallengeSettler.settlementOf(attempt("ch-1", "NORMAL", ChallengeVerdict.NONE, true)));
    }
}
