package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * JPA entity representing an idempotency key used to deduplicate
 * retries of the PUT parameters endpoint (US-01 T12).
 * Stored in the administration logical schema.
 */
@Entity
@Table(name = "idempotency_key", schema = "administration")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IdempotencyKey {

    /**
     * Maximum length accepted for the Idempotency-Key header
     * (a UUID v4 is recommended).
     */
    public static final int ID_MAX_LENGTH = 200;

    /**
     * Maximum length of the parameter identifier (e.g. PAR-01),
     * matching GlobalParameter.
     */
    public static final int PARAM_KEY_MAX_LENGTH = 50;

    /**
     * Value of the Idempotency-Key header sent by the client
     * (a UUID v4 is recommended).
     */
    @Id
    @Column(name = "id", nullable = false, updatable = false, length = ID_MAX_LENGTH)
    private String id;

    /**
     * Identifier of the parameter the change was applied to (e.g. PAR-01).
     */
    @Column(name = "param_key", nullable = false, length = PARAM_KEY_MAX_LENGTH)
    private String paramKey;

    /**
     * Already generated response (serialized as JSON), returned as-is
     * on a replay of the same key.
     */
    @Column(name = "response_body", nullable = false, columnDefinition = "TEXT")
    private String responseBody;

    /**
     * When the key was recorded. Used to compute expiration (TTL).
     */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
