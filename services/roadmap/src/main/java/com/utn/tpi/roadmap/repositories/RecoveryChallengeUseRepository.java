package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.RecoveryChallengeUseEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Intentos de recuperación ya consumidos, para rotar el desafío del nodo
 * en el próximo intento.
 */
public interface RecoveryChallengeUseRepository extends JpaRepository<RecoveryChallengeUseEntity, UUID> {

    /**
     * Indica si el evento de cierre ya rotó el nodo.
     * @param eventId evento del envelope
     * @return true cuando ya se registró
     */
    boolean existsByEventId(UUID eventId);

    /**
     * Indica si el intento ya rotó el nodo (un intento rota una sola vez).
     * @param attemptId intento del Motor
     * @return true cuando ya se registró
     */
    boolean existsByAttemptId(UUID attemptId);

    /**
     * Último uso del nodo, ordenado por el cierre del intento, no por su llegada.
     * @param studentId alumno
     * @param nodeId nodo de recuperación
     * @return último uso, o vacío cuando todavía no jugó ninguna recuperación
     */
    Optional<RecoveryChallengeUseEntity> findTopByStudentIdAndNodeIdOrderByUsedAtDescIdDesc(
            UUID studentId, UUID nodeId);
}
