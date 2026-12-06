package ar.edu.utn.frc.tup.p4.dtos.hu16;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Request body for {@code POST /evaluations} (HU16).
 *
 * <p>Sent by the G09 engine-challenge-service to trigger the closure of a student's
 * theoretical attempt. Student answers are NOT included here: they are read from
 * the draft stored by the student's earlier interactions.</p>
 *
 * <p>CI-77 - this payload alone does not prove the caller is G09. The endpoint
 * additionally requires a valid {@code X-Firma-Despacho} header and the
 * {@code X-Service-Id: engine-challenge-service} identity header.</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ClosureDispatchRequest {

    /**
     * Identifier of the delivery being closed.
     * Acts as the idempotency key for this operation (HU16-CA2).
     */
    @NotNull
    @JsonProperty("delivery_id")
    private UUID deliveryId;

    /**
     * Optional attempt number for this delivery (CI-22).
     * If provided, must be at least 1.
     */
    @jakarta.validation.constraints.Min(1)
    @JsonProperty("attempt_number")
    private Integer attemptNumber;

    /** Binding between the content and its version at dispatch time. */
    @NotNull
    @Valid
    @JsonProperty("content_binding")
    private ContentBindingDto contentBinding;

}
