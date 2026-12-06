package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.Institution;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access for institutions.
 */
public interface InstitutionRepository extends JpaRepository<Institution, UUID> {

    /**
     * Finds an active institution by its identifier.
     * @param id institution identifier
     * @return the active institution when it exists
     */
    Optional<Institution> findByIdAndActiveTrue(UUID id);

    /**
     * Finds an active institution by its name.
     *
     * @param name institution name
     * @return the active institution when it exists
     */
    Optional<Institution> findByNameAndActiveTrue(String name);

    /**
     * Lists the active institutions.
     *
     * @return active institutions
     */
    List<Institution> findAllByActiveTrue();

    /**
     * Reads an active institution locking its row, so concurrent course imports
     * serialize the creation of a subject with the same normalized name.
     *
     * @param id institution identifier
     * @return the locked active institution when it exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Institution i where i.id = :id and i.active = true")
    Optional<Institution> findLockedActiveById(@Param("id") UUID id);
}
