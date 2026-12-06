package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import com.utn.tpi.roadmap.models.ChestRewardStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Intentos del cofre de cada alumno. */
public interface ChestAttemptRepository extends JpaRepository<ChestAttemptEntity, UUID> {

    /**
     * Intento de un alumno en una cohorte.
     * @param id intento
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @return el intento, si es suyo
     */
    Optional<ChestAttemptEntity> findByIdAndCourseCohortIdAndStudentId(UUID id, UUID courseCohortId, UUID studentId);

    /**
     * Igual que la lectura común, con la fila bloqueada: dos elecciones simultáneas
     * del mismo intento se ordenan y no pueden resolverlo dos veces.
     * @param id intento
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @return el intento, si es suyo
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM ChestAttemptEntity a WHERE a.id = :id AND a.courseCohortId = :courseCohortId "
            + "AND a.studentId = :studentId")
    Optional<ChestAttemptEntity> findForUpdate(@Param("id") UUID id, @Param("courseCohortId") UUID courseCohortId,
                                               @Param("studentId") UUID studentId);

    /**
     * Intento bloqueado para registrar el resultado del crédito.
     * @param id intento
     * @return el intento, si existe
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM ChestAttemptEntity a WHERE a.id = :id")
    Optional<ChestAttemptEntity> findForSettlement(@Param("id") UUID id);

    /**
     * Premios que siguen sin resolver, los más viejos primero.
     * @param status estado buscado
     * @param resolvedBefore solo intentos terminados antes de este momento
     * @param page tope de la corrida
     * @return los intentos
     */
    List<ChestAttemptEntity> findByRewardStatusAndResolvedAtBeforeOrderByResolvedAtAsc(
            ChestRewardStatus status, Instant resolvedBefore, Pageable page);

    /**
     * Último intento de un alumno en una cohorte.
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @return el intento más reciente si existe
     */
    Optional<ChestAttemptEntity> findTopByCourseCohortIdAndStudentIdOrderByCreatedAtDesc(UUID courseCohortId, UUID studentId);

    /**
     * Cantidad de intentos de un alumno en una cohorte.
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @return total de intentos registrados
     */
    long countByCourseCohortIdAndStudentId(UUID courseCohortId, UUID studentId);
}
