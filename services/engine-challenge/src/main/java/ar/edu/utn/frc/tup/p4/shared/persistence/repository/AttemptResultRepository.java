package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistencia de resultados académicos normalizados de intentos. */
public interface AttemptResultRepository
        extends JpaRepository<AttemptResultEntity, UUID> {

    /**
     * Busca el resultado academico correspondiente a un intento.
     *
     * @param attemptId Identificador del intento
     * @return Resultado academico si fue evaluado
     */
    Optional<AttemptResultEntity> findByAttemptId(UUID attemptId);

    /**
     * Busca los resultados de un conjunto de intentos.
     *
     * @param attemptIds identificadores de los intentos
     * @return resultados académicos asociados
     */
    @Query("SELECT r FROM AttemptResultEntity r WHERE r.attemptId IN :attemptIds AND r.deletedAt IS NULL")
    List<AttemptResultEntity> findByAttemptIdIn(@Param("attemptIds") Collection<UUID> attemptIds);

    /**
     * Finds the first result recorded for an attempt.
     *
     * @param attemptId attempt identifier
     * @return the result if present
     */
    Optional<AttemptResultEntity> findFirstByAttemptId(UUID attemptId);
}
