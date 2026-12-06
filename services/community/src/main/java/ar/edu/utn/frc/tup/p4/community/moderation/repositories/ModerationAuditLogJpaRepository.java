package ar.edu.utn.frc.tup.p4.community.moderation.repositories;

import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for accessing moderation audit logs.
 */
@Repository
public interface ModerationAuditLogJpaRepository
        extends JpaRepository<ModerationAuditLogEntity, UUID>, JpaSpecificationExecutor<ModerationAuditLogEntity> {

    /**
     * Finds the most recent audit record of a given action on a target.
     *
     * @param targetType target entity type (e.g. POST)
     * @param targetId target entity unique identifier
     * @param action moderation action identifier (e.g. HIDE_CONTENT)
     * @return the most recent matching entry, or null when there is none
     */
    ModerationAuditLogEntity findFirstByTargetTypeAndTargetIdAndActionOrderByCreatedAtDesc(
            String targetType, UUID targetId, String action);

    /**
     * Finds, for each of the given targets, the instant of its latest audit record.
     *
     * @param targetIds identifiers of the audited targets
     * @return one row per target that has at least one audit record
     */
    @Query("select a.targetType as targetType, a.targetId as targetId, max(a.createdAt) as lastModifiedAt "
            + "from ModerationAuditLogEntity a where a.targetId in :targetIds "
            + "group by a.targetType, a.targetId")
    List<LastModification> findLastModifications(@Param("targetIds") Collection<UUID> targetIds);

    /** Latest audit instant of one target. */
    interface LastModification {

        /**
         * Returns the type of the audited target.
         *
         * @return target type
         */
        String getTargetType();

        /**
         * Returns the identifier of the audited target.
         *
         * @return target identifier
         */
        UUID getTargetId();

        /**
         * Returns the instant of the latest audit record.
         *
         * @return latest audit instant
         */
        Instant getLastModifiedAt();
    }
}
