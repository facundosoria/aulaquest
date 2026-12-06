package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ItemAuditEntity;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Persistence access to the audit trail of the bank (HU11).
 */
@Repository
public interface ItemAuditRepository extends NoDeleteRepository<ItemAuditEntity, Long> {

    /**
     * Lists the audit entries of an item, oldest first.
     *
     * <p>Breaks ties on {@code id}: on Windows {@code Instant.now()} can collide at
     * millisecond granularity, so two entries of the same request would otherwise
     * have an undefined order.</p>
     *
     * @param itemId the audited item
     * @return the audit entries in chronological, deterministic order
     */
    List<ItemAuditEntity> findByItemIdOrderByOccurredAtAscIdAsc(Long itemId);
}
