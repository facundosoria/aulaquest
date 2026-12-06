package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.RecoveryGenerationJobEntity;
import com.utn.tpi.roadmap.models.RecoveryJobStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Jobs de recuperación de vida por sección.
 */
public interface RecoveryGenerationJobRepository extends JpaRepository<RecoveryGenerationJobEntity, UUID> {

    /**
     * Indica si la sección ya tiene un job ocupando su lugar activo.
     * @param sectionId sección
     * @return true si hay un job activo
     */
    boolean existsBySectionIdAndActiveSlotIsNotNull(UUID sectionId);

    /**
     * Job activo de una sección.
     * @param sectionId sección
     * @return el job más reciente que sigue activo
     */
    Optional<RecoveryGenerationJobEntity> findFirstBySectionIdAndActiveSlotIsNotNullOrderByCreatedAtDesc(
            UUID sectionId);

    /**
     * Jobs de una cohorte para la vista del staff.
     * @param courseCohortId cohorte
     * @return jobs del más nuevo al más viejo
     */
    List<RecoveryGenerationJobEntity> findByCourseCohortIdOrderByCreatedAtDesc(UUID courseCohortId);

    /**
     * Jobs de una sección.
     * @param sectionId sección
     * @return jobs del más nuevo al más viejo
     */
    List<RecoveryGenerationJobEntity> findBySectionIdOrderByCreatedAtDesc(UUID sectionId);

    /**
     * Job de una cohorte, para no exponer jobs de otro curso.
     * @param id job
     * @param courseCohortId cohorte
     * @return el job, si pertenece a la cohorte
     */
    Optional<RecoveryGenerationJobEntity> findByIdAndCourseCohortId(UUID id, UUID courseCohortId);

    /**
     * Job con la fila bloqueada hasta el commit: el pedido del docente y el reintento
     * no pueden cerrar el mismo job a la vez.
     * @param id job
     * @return el job, si existe
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from RecoveryGenerationJobEntity j where j.id = :id")
    Optional<RecoveryGenerationJobEntity> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Ids de los jobs en un estado listos para reintentar, los más viejos primero.
     * @param status estado
     * @param now momento de corte
     * @return ids de los jobs vencidos
     */
    @Query("select j.id from RecoveryGenerationJobEntity j where j.status = :status "
            + "and j.nextAttemptAt <= :now order by j.nextAttemptAt asc")
    List<UUID> findDueIds(@Param("status") RecoveryJobStatus status, @Param("now") Instant now);

    /**
     * Reserva una publicación vencida con su id: solo una instancia obtiene 1.
     * @param id job
     * @param now momento de corte
     * @param leaseUntil hasta cuándo queda reservado
     * @param leaseId id de esta reserva
     * @return 1 si esta llamada lo reservó, 0 si ya no estaba vencido
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RecoveryGenerationJobEntity j set j.nextAttemptAt = :leaseUntil, j.publishLeaseId = :leaseId "
            + "where j.id = :id "
            + "and j.status = com.utn.tpi.roadmap.models.RecoveryJobStatus.PUBLISHING "
            + "and j.nextAttemptAt <= :now")
    int claimDue(@Param("id") UUID id, @Param("now") Instant now, @Param("leaseUntil") Instant leaseUntil,
                 @Param("leaseId") UUID leaseId);
}
