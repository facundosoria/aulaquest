package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Repository of chest prizes ({@link ChestRewardEntity}, US-12002). Lookups
 * ignore logically deleted prizes.
 */
@Repository
public interface ChestRewardRepository extends JpaRepository<ChestRewardEntity, Long> {

    /**
     * Lists the non-deleted prizes of a chest in display order; equal
     * positions keep insertion order.
     *
     * @param organizationId organization of the caller
     * @param chestId chest identifier
     * @return prizes ordered by position, then by id
     */
    List<ChestRewardEntity> findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(UUID organizationId,
            Long chestId);

    /**
     * Lists the non-deleted prizes of several chests in one query, grouped by
     * chest and in display order (US-12002 T06). The caller has already
     * checked that every chest belongs to its course.
     *
     * @param organizationId organization of the caller
     * @param chestIds chest identifiers
     * @return prizes ordered by chest, position and id
     */
    List<ChestRewardEntity> findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(
            UUID organizationId, Collection<Long> chestIds);
}
