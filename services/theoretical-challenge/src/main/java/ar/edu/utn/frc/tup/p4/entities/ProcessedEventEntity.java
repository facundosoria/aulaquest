package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * HU66 CA3: un evento del bus que ya se proceso; su {@code eventId} no se vuelve a aplicar.
 *
 * <p>HU112: the key is {@code (organization_id, event_id)}. The organization is the one of the local row
 * the event acts on, so the same {@code event_id} in two organizations is two independent facts.</p>
 */
@Entity
@Table(name = "processed_event", schema = "teoricos")
@IdClass(ProcessedEventEntity.Key.class)
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedEventEntity extends SoftDeletable {

    /** Largo del tipo de evento, igual que en el outbox. */
    private static final int TYPE_LENGTH = 64;

    /** HU112 - The organization of the row the event acted on. */
    @Id
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** El {@code eventId} del sobre. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** El tipo, para poder leer la tabla sin cruzarla con nada. */
    @Column(name = "event_type", nullable = false, length = TYPE_LENGTH)
    private String eventType;

    /** Cuando se proceso, en UTC. */
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    /**
     * HU112 - The composite key of a processed event.
     *
     * @param organizationId the organization of the row the event acted on
     * @param eventId        the {@code event_id} of the envelope
     */
    public record Key(UUID organizationId, UUID eventId) implements Serializable {
    }
}
