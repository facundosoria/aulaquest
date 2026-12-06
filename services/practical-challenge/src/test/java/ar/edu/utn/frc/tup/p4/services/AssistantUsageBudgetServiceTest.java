package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.AssistantUsageBudgetRequest;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AssistantUsageBudgetServiceTest {
    @Test
    void readsAnUnsetBudgetAndChecksView() {
        var repository = mock(PracticalChallengeJpaRepository.class);
        var access = mock(ChallengeAccessPolicy.class);
        var challenge = PracticalChallengeEntity.builder().id("challenge").build();
        when(repository.findById("challenge")).thenReturn(Optional.of(challenge));
        var result = new AssistantUsageBudgetService(repository, access).get("challenge", "teacher");
        assertNull(result.maxTurns());
        assertNull(result.updatedAt());
        verify(access).requireView(challenge, "teacher");
    }

    @Test
    void replacesTheBudgetUnderTheReferenceLockOnlyAfterEditAuthorization() {
        var repository = mock(PracticalChallengeJpaRepository.class);
        var access = mock(ChallengeAccessPolicy.class);
        var challenge = PracticalChallengeEntity.builder().id("challenge").build();
        when(repository.findByIdForReferenceUpdate("challenge")).thenReturn(Optional.of(challenge));
        var result = new AssistantUsageBudgetService(repository, access).put("challenge", "teacher",
                new AssistantUsageBudgetRequest(5));
        verify(access).requireEdit(challenge, "teacher");
        verify(repository).findByIdForReferenceUpdate("challenge");
        assertEquals(5, result.maxTurns());
        assertNotNull(result.updatedAt());
        assertEquals("teacher", challenge.getAssistantBudgetUpdatedBy());
        var cleared = new AssistantUsageBudgetService(repository, access).put("challenge", "teacher",
                new AssistantUsageBudgetRequest(null));
        assertNull(cleared.maxTurns());
        assertNull(challenge.getAssistantMaxTurns());
    }

    @Test
    void deniesForeignOrganizationBeforeChangingTheBudget() {
        var repository = mock(PracticalChallengeJpaRepository.class);
        var policy = new ChallengeAccessPolicy(mock(RequestTeachingMemberships.class));
        var organization = mock(ar.edu.utn.frc.tup.p4.config.OrganizationAccess.class);
        policy.setOrganizationAccess(organization);
        var challenge = PracticalChallengeEntity.builder().id("challenge").build();
        when(repository.findById("challenge")).thenReturn(Optional.of(challenge));
        when(repository.findByIdForReferenceUpdate("challenge")).thenReturn(Optional.of(challenge));
        doThrow(new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException()).when(organization)
                .requireChallenge(challenge);
        var service = new AssistantUsageBudgetService(repository, policy);
        assertThrows(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class,
                () -> service.get("challenge", "teacher"));
        assertThrows(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class,
                () -> service.put("challenge", "teacher", new AssistantUsageBudgetRequest(1)));
        assertNull(challenge.getAssistantBudgetUpdatedAt());
    }
}
