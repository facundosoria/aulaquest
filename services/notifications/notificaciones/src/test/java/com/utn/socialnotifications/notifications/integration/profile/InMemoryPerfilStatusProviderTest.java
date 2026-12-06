package com.utn.socialnotifications.notifications.integration.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InMemoryPerfilStatusProviderTest {

    private InMemoryPerfilStatusProvider provider;

    @BeforeEach
    void setUp() {
        provider = new InMemoryPerfilStatusProvider();
    }

    @Test
    void returnsConfiguredStudentsWithoutFiltering() {
        StudentAccountStatus incompleteProfile = new StudentAccountStatus(
                UUID.randomUUID(), Organizations.ORG_A, Instant.now(), false, Instant.now());
        StudentAccountStatus pendingTour = new StudentAccountStatus(
                UUID.randomUUID(), Organizations.ORG_A, Instant.now(), true, null);
        StudentAccountStatus allCompleted = new StudentAccountStatus(
                UUID.randomUUID(), Organizations.ORG_A, Instant.now(), true, Instant.now());

        provider.configure(List.of(incompleteProfile, pendingTour, allCompleted));

        List<StudentAccountStatus> result = provider.findActiveStudentsStatus();

        assertEquals(3, result.size());
        assertTrue(result.contains(incompleteProfile));
        assertTrue(result.contains(pendingTour));
        assertTrue(result.contains(allCompleted));
    }

    @Test
    void propagatesErrorExplicitlyWhenFailureIsSimulated() {
        provider.simulateFailureOnNextCall();

        assertThrows(IllegalStateException.class, () -> provider.findActiveStudentsStatus());

        // The error flag must have been reset after failing, returning the original empty list.
        assertTrue(provider.findActiveStudentsStatus().isEmpty());
    }

    @Test
    void clearsStateCorrectly() {
        provider.configure(List.of(
                new StudentAccountStatus(UUID.randomUUID(), Organizations.ORG_A, Instant.now(), true, Instant.now())
        ));
        provider.simulateFailureOnNextCall();

        provider.clear();

        List<StudentAccountStatus> result = provider.findActiveStudentsStatus();
        assertTrue(result.isEmpty());
    }
}
