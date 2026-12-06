package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.AuditOperation;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * CI-76 - Las marcas temporales se modelan como Instant y persisten como timestamptz.
 *
 * <p>Audit entry for a bank operation: who did what, on which item, and when (HU11
 * CA4). It never stores the criterion nor the full statement, and keeps no foreign
 * key to the item on purpose, so the trail survives whatever happens to the item.</p>
 */
@Entity
@Table(name = "item_audit", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class ItemAuditEntity {

    /** Max length for the author identifier, matching the items table. */
    private static final int AUTHOR_ID_LENGTH = 64;

    /** Max length for the operation name. */
    private static final int OPERATION_LENGTH = 20;

    /** Identity of the audit entry. */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "item_audit_id_seq")
    @SequenceGenerator(name = "item_audit_id_seq", sequenceName = "teoricos.item_audit_id_seq",
            allocationSize = PersistenceBatching.ID_ALLOCATION_SIZE)
    private Long id;

    /** The item the operation acted on. */
    @Column(name = "item_id", nullable = false)
    private Long itemId;

    /** Id of the author that performed the operation. */
    @Column(name = "author_id", nullable = false, length = AUTHOR_ID_LENGTH)
    private String authorId;

    /** Which operation was performed. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = OPERATION_LENGTH)
    private AuditOperation operation;

    /** Instant the operation happened in UTC. */
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    /**
     * Builds an audit entry for one operation.
     *
     * @param auditedItemId     the item the operation acted on
     * @param actingAuthorId    author that performed the operation
     * @param performedOperation which operation was performed
     * @param when              instant the operation happened
     */
    public ItemAuditEntity(final Long auditedItemId, final String actingAuthorId,
                           final AuditOperation performedOperation, final Instant when) {
        this.itemId = auditedItemId;
        this.authorId = actingAuthorId;
        this.operation = performedOperation;
        this.occurredAt = when;
    }
}
