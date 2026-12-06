package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortGroupMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence access for active cohort-group memberships.
 */
@Repository
public interface CohortGroupMemberRepository extends JpaRepository<CohortGroupMember, UUID> {

    /**
     * Checks whether an enrollment currently belongs to an active group.
     *
     * @param cohortGroupId group identifier
     * @param enrollmentId enrollment identifier
     * @return true when both the membership and the group are active
     */
    @Query("SELECT CASE WHEN COUNT(member) > 0 THEN true ELSE false END "
            + "FROM CohortGroupMember member "
            + "WHERE member.cohortGroup.id = :cohortGroupId "
            + "AND member.enrollment.id = :enrollmentId "
            + "AND member.active = true "
            + "AND member.cohortGroup.active = true")
    boolean hasActiveMembershipInActiveGroup(@Param("cohortGroupId") UUID cohortGroupId,
                                              @Param("enrollmentId") UUID enrollmentId);

    /**
     * Finds an active membership between one enrollment and one group.
     *
     * @param cohortGroupId group identifier
     * @param enrollmentId enrollment identifier
     * @return active membership when it exists
     */
    Optional<CohortGroupMember> findByCohortGroupIdAndEnrollmentIdAndActiveTrue(
            UUID cohortGroupId, UUID enrollmentId);

    /**
     * Finds all active memberships for a specific enrollment.
     *
     * @param enrollmentId identifier of the enrollment
     * @return list of active memberships
     */
    List<CohortGroupMember> findAllByEnrollmentIdAndActiveTrue(UUID enrollmentId);

    /**
     * Loads active group memberships for a page of enrollments in one query.
     *
     * @param enrollmentIds enrollment identifiers
     * @return active memberships with their groups loaded
     */
    @Query("SELECT member FROM CohortGroupMember member "
            + "JOIN FETCH member.cohortGroup cohortGroup "
            + "WHERE member.enrollment.id IN :enrollmentIds "
            + "AND member.active = true AND cohortGroup.active = true")
    List<CohortGroupMember> findActiveByEnrollmentIds(
            @Param("enrollmentIds") List<UUID> enrollmentIds);

    /**
     * Finds all active memberships belonging to a cohort group.
     *
     * @param cohortGroupId group identifier
     * @return active group memberships
     */
    List<CohortGroupMember> findAllByCohortGroupIdAndActiveTrue(UUID cohortGroupId);
}
