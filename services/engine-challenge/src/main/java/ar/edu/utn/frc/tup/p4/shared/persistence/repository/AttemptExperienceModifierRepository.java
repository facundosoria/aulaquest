package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceModifierEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence of the modifiers applied to a closed attempt experience breakdown. */
public interface AttemptExperienceModifierRepository
        extends JpaRepository<AttemptExperienceModifierEntity, UUID> {

    /**
     * Lists the stored modifiers of an attempt in application order.
     *
     * @param attemptId attempt identifier
     * @return stored modifiers, possibly empty, never null
     */
    List<AttemptExperienceModifierEntity> findByAttemptIdOrderByPosition(UUID attemptId);

    /**
     * Removes every stored modifier of an attempt before it is replaced. The
     * bulk delete runs when issued, so a replacement cannot collide with the
     * reused positions.
     *
     * @param attemptId attempt identifier
     */
    @Modifying
    @Query("delete from AttemptExperienceModifierEntity modifier where modifier.attemptId = :attemptId")
    void deleteByAttemptId(@Param("attemptId") UUID attemptId);
}
