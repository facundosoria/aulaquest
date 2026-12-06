package ar.edu.utn.frc.tup.p4.engine.kafka;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Payload of the {@code EXECUTION_COMPLETED} event of the sandbox. It is a
 * light notice, a claim check: it carries no result, only which run finished
 * and how. The result is fetched afterwards by the execution id. Both fields
 * are kept as text so an unexpected value is rejected by the adapter, which
 * parks the record, instead of failing the deserialization.
 *
 * <p>The wire is {@code snake_case} (contratos-kafka version 8, tpi-sandbox#273) and
 * has no camelCase alias. The sandbox also sends {@code idempotency_key},
 * {@code student_id}, {@code course_id} and the optional {@code profile_id},
 * {@code finished_at}, {@code attempt_id}, {@code sha} and {@code score}; this service
 * does not need them (it fetches the result by execution id), so they are ignored. An
 * optional field that does not apply is absent, never {@code null}.
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class SandboxExecutionCompletedPayload {

    /**
     * Id of the run within the sandbox (a UUID), which is also the message key.
     */
    @JsonProperty("execution_id")
    private String executionId;

    /**
     * Terminal status of the run; see {@link SandboxExecutionStatus}.
     */
    @JsonProperty("status")
    private String status;

    /** Attempt or correlation key that submitted this sandbox execution. */
    @JsonProperty("attempt_id")
    private String attemptId;
}
