package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** First completed practical content notification reported by Tema 05. */
@Entity
@Table(name = "practical_content_receipt")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PracticalContentReceiptEntity {

    /** Motor challenge identifier. */
    @Id
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;

    /** Unique platform event identifier. */
    @Column(name = "event_id", unique = true)
    private UUID eventId;

    /** Time at which Motor received the event. */
    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    /** Creates a receipt for an accepted content event.
     * @param id challenge identifier
     * @param event unique event identifier
     * @param at local receipt time
     */
    public PracticalContentReceiptEntity(UUID id, UUID event, LocalDateTime at) {
        this.challengeId = id;
        this.eventId = event;
        this.receivedAt = at;
    }

    /** Attaches a late first-content event after HTTP confirmed its existence.
     * @param event actual platform event identity
     */
    public void attachEvent(UUID event) {
        this.eventId = event;
    }
}
