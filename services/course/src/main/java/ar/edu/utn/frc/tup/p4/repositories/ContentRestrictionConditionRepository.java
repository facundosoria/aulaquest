package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/** Persistence access for content restriction conditions. */
@Repository
public interface ContentRestrictionConditionRepository
        extends JpaRepository<ContentRestrictionCondition, UUID> {

    /**
     * Checks if any active restriction condition references the given cohort group
     * within an active restriction set.
     *
     * @param cohortGroupId group identifier
     * @return true when an active condition references the group
     */
    @Query("""
            SELECT COUNT(c) > 0
            FROM ContentRestrictionCondition c
            WHERE c.cohortGroup.id = :cohortGroupId
              AND c.active = true
              AND c.restrictionSet.active = true
            """)
    boolean existsActiveByCohortGroupId(@Param("cohortGroupId") UUID cohortGroupId);
}
