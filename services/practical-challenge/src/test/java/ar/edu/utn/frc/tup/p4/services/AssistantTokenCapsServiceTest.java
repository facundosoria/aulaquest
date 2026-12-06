package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.AssistantTokenCapsRequest;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AssistantTokenCapsServiceTest {
    @Test
    void readsUnsetLimitsAndChecksView() {
        var repository = mock(PracticalChallengeJpaRepository.class);
        var access = mock(ChallengeAccessPolicy.class);
        var challenge = PracticalChallengeEntity.builder().id("challenge").build();
        when(repository.findById("challenge")).thenReturn(Optional.of(challenge));
        var result = new AssistantTokenCapsService(repository, access).get("challenge", "teacher");
        assertNull(result.socraticTutorMaxTokens());
        assertNull(result.assistedMaxTokens());
        assertNull(result.agentMaxTokens());
        assertNull(result.updatedAt());
        verify(access).requireView(challenge, "teacher");
    }

    @Test
    void replacesLimitsOnlyAfterEditAuthorization() {
        var repository = mock(PracticalChallengeJpaRepository.class);
        var access = mock(ChallengeAccessPolicy.class);
        var challenge = PracticalChallengeEntity.builder().id("challenge").build();
        when(repository.findByIdForReferenceUpdate("challenge")).thenReturn(Optional.of(challenge));
        var result = new AssistantTokenCapsService(repository, access).put("challenge", "teacher",
                new AssistantTokenCapsRequest(null, 40, 100));
        verify(access).requireEdit(challenge, "teacher");
        assertEquals(40, result.assistedMaxTokens());
        assertEquals(100, result.agentMaxTokens());
        assertNotNull(result.updatedAt());
        assertEquals("teacher", challenge.getAssistantTokenCapsUpdatedBy());
    }
    @Test
    void deniesForeignOrganizationBeforeChangingLimits() {
        var repository = mock(PracticalChallengeJpaRepository.class);
        var policy = new ChallengeAccessPolicy(mock(RequestTeachingMemberships.class));
        var organization = mock(ar.edu.utn.frc.tup.p4.config.OrganizationAccess.class);
        policy.setOrganizationAccess(organization);
        var challenge = PracticalChallengeEntity.builder().id("challenge").build();
        when(repository.findById("challenge")).thenReturn(Optional.of(challenge));
        when(repository.findByIdForReferenceUpdate("challenge")).thenReturn(Optional.of(challenge));
        doThrow(new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException()).when(organization).requireChallenge(challenge);
        var service = new AssistantTokenCapsService(repository, policy);
        assertThrows(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class, () -> service.get("challenge", "teacher"));
        assertThrows(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class,
                () -> service.put("challenge", "teacher", new AssistantTokenCapsRequest(1, 2, 3)));
        assertNull(challenge.getAssistantTokenCapsUpdatedAt());
    }}
