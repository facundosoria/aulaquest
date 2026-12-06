package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.models.LivesPolicy;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/**
 * El editor no crea ni convierte nodos en recuperación: los provisiona el backend. Un nodo que ya
 * era de recuperación conserva su política al editar otros campos.
 */
@SuppressWarnings("PMD.CommentSize")
public final class RecoveryPolicyGuard {

    private RecoveryPolicyGuard() {
    }

    /**
     * Valida el cambio de política de un nodo.
     * @param systemManaged si la recuperación la gestiona el backend
     * @param nodeId nodo editado, o null en el alta
     * @param currentPolicy política vigente, o null en el alta
     * @param requestedPolicy política resultante
     * @throws ApiException 400 si el editor intenta crear o convertir a recuperación
     */
    public static void requireAllowed(boolean systemManaged, UUID nodeId,
                                      LivesPolicy currentPolicy, LivesPolicy requestedPolicy) {
        if (systemManaged && requestedPolicy == LivesPolicy.RECOVERY
                && currentPolicy != LivesPolicy.RECOVERY) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.recovery-system-managed", nodeId);
        }
    }
}
