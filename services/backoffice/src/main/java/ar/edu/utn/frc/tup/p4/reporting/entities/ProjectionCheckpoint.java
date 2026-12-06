package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Position of a projector over {@code reporting.ingested_event} (#305, V26):
 * the (receivedAt, id) of the last event it projected.
 */
@Entity
@Table(name = "projection_checkpoint", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ProjectionCheckpoint {

    /** Maximum character length of the projector name. */
    private static final int PROJECTOR_LENGTH = 64;

    /** Name of the projector, e.g. "cohort-read-model". */
    @Id
    @Column(name = "projector", nullable = false, length = PROJECTOR_LENGTH)
    private String projector;

    /** receivedAt of the last projected event. */
    @Column(name = "last_received_at", nullable = false)
    private OffsetDateTime lastReceivedAt;

    /** Row id of the last projected event, breaks ties on receivedAt. */
    @Column(name = "last_event_row_id", nullable = false)
    private UUID lastEventRowId;

    /** Instant the position last moved. */
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    /**
     * Checkpoint placed before every ingested event.
     *
     * @param projector the projector name
     * @return the initial checkpoint
     */
    public static ProjectionCheckpoint initial(String projector) {
        return new ProjectionCheckpoint(projector,
                OffsetDateTime.ofInstant(Instant.EPOCH, ZoneOffset.UTC), new UUID(0L, 0L), null);
    }

    /** Stamps the instant the position moved. */
    @PrePersist
    @PreUpdate
    void stampUpdatedAt() {
        updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
    }
}
