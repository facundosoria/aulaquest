package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChallengePoolDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengePoolDrawKey;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/** Draws of the challenge pool variants to students (V129). */
public interface ChallengePoolDrawJpaRepository
        extends JpaRepository<ChallengePoolDrawEntity, ChallengePoolDrawKey> {

    /**
     * Counts how many students each variant has been drawn to. A variant
     * without draws is absent.
     * @param variantIds the variant rows
     * @return one row per variant with draws: the variant id and the count,
     *         as {@code [String, Long]}
     */
    @Query("select d.key.variantId, count(d) from ChallengePoolDrawEntity d "
            + "where d.key.variantId in :variantIds group by d.key.variantId")
    List<Object[]> countByVariantIds(@Param("variantIds") Collection<String> variantIds);

    /**
     * Tells whether a variant has already been drawn to a student.
     * @param variantId the variant row
     * @param studentId the student
     * @return {@code true} when the draw is recorded
     */
    boolean existsByKeyVariantIdAndKeyStudentId(String variantId, String studentId);
}
