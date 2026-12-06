package ar.edu.utn.frc.tup.p4.llm.motor;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

/** Frozen notification and durable delivery state. */
@Entity
@Table(name = "motor_ai_outbox", uniqueConstraints = @UniqueConstraint(columnNames = {"attempt_id", "identity_key"}))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class MotorDeliveryEntity {
    /** UUID string length. */
    private static final int ID_LENGTH = 36;
    /** Logical key maximum length. */
    private static final int KEY_LENGTH = 64;
    /** Kind and state maximum length. */
    private static final int STATE_LENGTH = 16;
    /** W3C traceparent length. */
    private static final int TRACE_LENGTH = 55;
    /** Platform request identifier maximum length. */
    private static final int REQUEST_LENGTH = 200;
    /** Safe diagnostic maximum length. */
    private static final int ERROR_LENGTH = 100;
    /** Stable notification identity. */
    @Id
    private UUID id;
    /** Owning attempt. */
    @Column(name = "attempt_id", nullable = false, length = ID_LENGTH)
    private String attemptId;
    /** Organization of the owning attempt when this notification was created. */
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;
    /** Logical deduplication key within the attempt. */
    @Column(name = "identity_key", nullable = false, length = KEY_LENGTH)
    private String identityKey;
    /** Announcement, result or final correction. */
    @Column(nullable = false, length = STATE_LENGTH)
    private String kind;
    /** Frozen transport body. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false)
    private String body;
    /** Captured W3C trace context. */
    @Column(nullable = false, length = TRACE_LENGTH)
    private String traceparent;
    /** Captured request correlation. */
    @Column(name = "request_id", nullable = false, length = REQUEST_LENGTH)
    private String requestId;
    /** Pending, delivered or blocked notification. */
    @Column(nullable = false, length = STATE_LENGTH)
    private String status;
    /** Notification creation time. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    /** Next eligible dispatch instant. */
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;
    /** Failed delivery attempts. */
    @Column(nullable = false)
    private int attempts;
    /** Safe diagnostic code without remote response content. */
    @Column(name = "last_error", length = ERROR_LENGTH)
    private String lastError;

    /** A replay after a lost acknowledgement uses exactly the same identity and body. */
    public void delivered() {
        status = "DELIVERED";
        lastError = "";
    }

    /** Safe diagnostics only; terminal rejections require operator reconciliation.
     * @param code safe failure code
     * @param blocked whether automatic retry must stop
     * @param retryAt next eligible retry
     */
    public void failed(String code, boolean blocked, Instant retryAt) {
        attempts++;
        lastError = code;
        status = blocked ? "BLOCKED" : "PENDING";
        nextAttemptAt = retryAt;
    }
}
