package ar.edu.utn.frc.tup.p4.dtos.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Error API DTO class.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class ErrorApi {

    /**
     * Timestamp when the error occurred.
     */
    private String timestamp;

    /**
     * Machine-readable error identifier, a URI under the
     * {@code https://tpi.utn.frc/errors/} prefix (RFC 9457 {@code type}).
     * Callers MUST branch on this field, never on {@code error}/{@code detail}
     * or the HTTP status alone.
     */
    private String type;

    /**
     * Error code number.
     */
    private Integer status;

    /**
     * Error Code name.
     */
    private String error;

    /**
     * Error Code description.
     */
    private String message;

    /**
     * Human-readable explanation of this specific error occurrence
     * (RFC 9457 {@code detail}). Carries the same content as {@link #message}.
     */
    private String detail;

    /**
     * Seconds the caller should wait before trying again (RFC 9457 extension
     * member, CON-600). Present only on {@code rate-limited} answers, next to the
     * {@code Retry-After} header, so a client that cannot read response headers
     * still gets the wait.
     */
    @JsonProperty("retry_after_seconds")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long retryAfterSeconds;

    /**
     * Why a session was revoked: {@code SUPERSEDED}, {@code LOGOUT} or
     * {@code ADMIN} (RFC 9457 extension member, CON-600). Present only on
     * {@code session-revoked} answers, so the desktop app can tell a new
     * pairing from another device apart from an administrative revocation.
     */
    @JsonProperty("revocation_reason")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String revocationReason;

    /**
     * Last sequence number the server accepted, sent with an out-of-sync event batch so
     * the client can resume its chain. Absent on every other error.
     */
    @JsonProperty("last_accepted_seq")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long lastAcceptedSeq;

    /** Hash of the last accepted event, sent together with {@code last_accepted_seq}. */
    @JsonProperty("last_accepted_hash")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String lastAcceptedHash;

    /** Hash of the last receipt, sent together with {@code last_accepted_seq}. */
    @JsonProperty("last_receipt_hash")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String lastReceiptHash;

    /** Component the refusal is about, when it is about one; mirrors {@code params.component}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String component;

    /**
     * Short human-readable summary of the problem (RFC 9457 {@code title}); the
     * reason phrase of the HTTP status unless the handler gives its own.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String title;

    /**
     * URI of the request that produced the error (RFC 9457 {@code instance}).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String instance;

    /**
     * Stable machine-readable error code, see {@code PracticalErrorCode}. Absent
     * on answers from advices not yet migrated to the common contract.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String code;

    /**
     * Parameters of the error, e.g. {@code dependency} or {@code retryAfterSeconds}.
     * Always serialized; keys are camelCase by contract.
     */
    @Builder.Default
    private Map<String, Object> params = new HashMap<>();

    /**
     * Invalid fields of a validation error. Always serialized, empty when the
     * error is not a field validation error.
     */
    @Builder.Default
    private List<ErrorFieldApi> errors = new ArrayList<>();
}
