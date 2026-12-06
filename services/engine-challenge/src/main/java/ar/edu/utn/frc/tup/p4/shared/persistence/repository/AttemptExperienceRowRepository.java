package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceRowEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence of the rubric rows of a closed attempt experience breakdown. */
public interface AttemptExperienceRowRepository extends JpaRepository<AttemptExperienceRowEntity, UUID> {

    /**
     * Lists the stored rows of an attempt in display order.
     *
     * @param attemptId attempt identifier
     * @return stored rows, possibly empty, never null
     */
    List<AttemptExperienceRowEntity> findByAttemptIdOrderByPosition(UUID attemptId);

    /**
     * Removes every stored row of an attempt before it is replaced. The bulk
     * delete runs when issued, so a replacement cannot collide with the
     * reused positions.
     *
     * @param attemptId attempt identifier
     */
    @Modifying
    @Query("delete from AttemptExperienceRowEntity row where row.attemptId = :attemptId")
    void deleteByAttemptId(@Param("attemptId") UUID attemptId);
}
