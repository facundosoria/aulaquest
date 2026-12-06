package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.models.LivesPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** El editor no crea ni convierte nodos en recuperación. */
class RecoveryPolicyGuardTest {

    @Test
    @DisplayName("rechaza crear un nodo de recuperación desde el editor")
    void requireAllowed_shouldRejectCreatingRecovery() {
        assertThrows(ApiException.class, () -> RecoveryPolicyGuard.requireAllowed(
                true, null, null, LivesPolicy.RECOVERY));
    }

    @Test
    @DisplayName("rechaza convertir un nodo común en recuperación")
    void requireAllowed_shouldRejectChangingToRecovery() {
        assertThrows(ApiException.class, () -> RecoveryPolicyGuard.requireAllowed(
                true, UUID.randomUUID(), LivesPolicy.STANDARD, LivesPolicy.RECOVERY));
    }

    @Test
    @DisplayName("permite conservar la recuperación de un nodo que ya la tenía")
    void requireAllowed_shouldAllowKeepingRecovery() {
        assertDoesNotThrow(() -> RecoveryPolicyGuard.requireAllowed(
                true, UUID.randomUUID(), LivesPolicy.RECOVERY, LivesPolicy.RECOVERY));
    }

    @Test
    @DisplayName("con la gestión apagada el editor puede crear recuperación")
    void requireAllowed_shouldAllowRecovery_whenSystemManagedIsOff() {
        assertDoesNotThrow(() -> RecoveryPolicyGuard.requireAllowed(
                false, null, null, LivesPolicy.RECOVERY));
    }
}
