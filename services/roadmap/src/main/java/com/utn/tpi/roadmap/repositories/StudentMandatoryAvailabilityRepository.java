package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.StudentMandatoryAvailabilityEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio de disponibilidad de desafíos por estudiante y cohorte (HU-252).
 */
public interface StudentMandatoryAvailabilityRepository
        extends JpaRepository<StudentMandatoryAvailabilityEntity, UUID> {

    /**
     * Resolves an id through a tenant-filtered query rather than a direct entity load.
     * @param id availability identifier
     * @return the state when it belongs to the current organization
     */
    @Override
    @Query("SELECT a FROM StudentMandatoryAvailabilityEntity a WHERE a.id = :id")
    Optional<StudentMandatoryAvailabilityEntity> findById(@Param("id") UUID id);

    /**
     * Busca el último estado emitido para un estudiante en una cohorte.
     *
     * @param courseCohortId cohorte
     * @param studentId estudiante
     * @return estado previo, si existe
     */
    Optional<StudentMandatoryAvailabilityEntity> findByCourseCohortIdAndStudentId(UUID courseCohortId, UUID studentId);

    /**
     * Busca y bloquea el estado del par cohorte/alumno. Sin el lock dos
     * recálculos concurrentes leerían el mismo estado y emitirían dos eventos.
     *
     * @param courseCohortId cohorte
     * @param studentId estudiante
     * @return estado previo, si existe
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM StudentMandatoryAvailabilityEntity a "
            + "WHERE a.courseCohortId = :courseCohortId AND a.studentId = :studentId")
    Optional<StudentMandatoryAvailabilityEntity> findWithLockByCourseCohortIdAndStudentId(
            @Param("courseCohortId") UUID courseCohortId, @Param("studentId") UUID studentId);
}
