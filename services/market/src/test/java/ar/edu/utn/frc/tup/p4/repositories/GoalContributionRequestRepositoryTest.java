package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionRequestEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@DisplayName("GoalContributionRequestRepository @DataJpaTest tests")
class GoalContributionRequestRepositoryTest {

    private static final Long GOAL_ID = 10L;
    private static final Long CONTRIBUTION_ID = 55L;
    private static final String STUDENT_ID_A = "STUDENT_501";
    private static final String STUDENT_ID_B = "STUDENT_502";
    private static final String FINGERPRINT = "f".repeat(64);

    @Autowired
    private GoalContributionRequestRepository requestRepository;

    @Autowired
    private TestEntityManager entityManager;

    private GoalContributionRequestEntity buildRequest(String studentId, String idempotencyKey) {
        return GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(GOAL_ID)
                .studentId(studentId)
                .idempotencyKey(idempotencyKey)
                .requestFingerprint(FINGERPRINT)
                .contributionId(CONTRIBUTION_ID)
                .requestedAmount(new BigDecimal("300.00"))
                .effectiveAmount(new BigDecimal("200.00"))
                .build();
    }

    @Test
    @DisplayName("saveAndFlush persists and rehydrates every field of GoalContributionRequestEntity")
    void saveAndFlush_shouldPersistAndRehydrateEveryField() {
        GoalContributionRequestEntity saved = requestRepository.saveAndFlush(
                buildRequest(STUDENT_ID_A, "idem-req-001"));
        entityManager.clear();

        GoalContributionRequestEntity reloaded =
                requestRepository.findById(saved.getId()).orElseThrow();
        assertNotNull(reloaded.getId());
        assertEquals(GOAL_ID, reloaded.getGoalId());
        assertEquals(STUDENT_ID_A, reloaded.getStudentId());
        assertEquals("idem-req-001", reloaded.getIdempotencyKey());
        assertEquals(FINGERPRINT, reloaded.getRequestFingerprint());
        assertEquals(CONTRIBUTION_ID, reloaded.getContributionId());
        assertEquals(new BigDecimal("300.00"), reloaded.getRequestedAmount());
        assertEquals(new BigDecimal("200.00"), reloaded.getEffectiveAmount());
        assertNotNull(reloaded.getCreatedAt());
    }

    @Test
    @DisplayName("CA3: duplicate (student_id, idempotency_key) is rejected by unique constraint")
    void saveAndFlush_shouldThrowDataIntegrityViolation_whenStudentAndIdempotencyKeyAreDuplicated() {
        requestRepository.saveAndFlush(buildRequest(STUDENT_ID_A, "shared-key"));

        GoalContributionRequestEntity duplicate = buildRequest(STUDENT_ID_A, "shared-key");

        assertThrows(DataIntegrityViolationException.class,
                () -> requestRepository.saveAndFlush(duplicate));
    }

    @Test
    @DisplayName("CA3: same idempotency_key for another student or another key for same student succeeds")
    void saveAndFlush_shouldSucceed_whenStudentOrIdempotencyKeyDiffers() {
        GoalContributionRequestEntity first = requestRepository.saveAndFlush(
                buildRequest(STUDENT_ID_A, "shared-key-diff"));
        GoalContributionRequestEntity otherStudent = requestRepository.saveAndFlush(
                buildRequest(STUDENT_ID_B, "shared-key-diff"));
        GoalContributionRequestEntity otherKey = requestRepository.saveAndFlush(
                buildRequest(STUDENT_ID_A, "other-key-diff"));

        assertNotNull(first.getId());
        assertNotNull(otherStudent.getId());
        assertNotNull(otherKey.getId());
    }

    @Test
    @DisplayName("findByStudentIdAndIdempotencyKey returns matching record and empty when not found")
    void findByStudentIdAndIdempotencyKey_shouldReturnMatchingRecordOrEmpty() {
        GoalContributionRequestEntity saved = requestRepository.saveAndFlush(
                buildRequest(STUDENT_ID_A, "idem-lookup-key"));

        Optional<GoalContributionRequestEntity> found =
                requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID_A, "idem-lookup-key");
        assertTrue(found.isPresent());
        assertEquals(saved.getId(), found.get().getId());
        assertEquals(new BigDecimal("200.00"), found.get().getEffectiveAmount());
        assertEquals(FINGERPRINT, found.get().getRequestFingerprint());

        assertTrue(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, 
                STUDENT_ID_B, "idem-lookup-key").isEmpty());
        assertTrue(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, 
                STUDENT_ID_A, "unknown-key").isEmpty());
    }
}
