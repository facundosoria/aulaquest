package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Body of a parameter update with value and optional metadata.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "New parameter value, optional metadata, and optional change justification.")
public class UpdateParameterRequestDto {

    /**
     * Upper bound of the change reason, matching the other contracts that
     * carry a reason.
     */
    public static final int REASON_MAX_LENGTH = 500;

    /**
     * Maximum length of the parameter human-readable name.
     */
    public static final int NAME_MAX_LENGTH = 100;

    /**
     * Optional updated name of the parameter.
     */
    @Size(max = NAME_MAX_LENGTH, message = "Name must contain at most {max} characters")
    @Schema(description = "Optional updated human-readable name of the parameter", example = "Max retries allowed")
    private String name;

    /**
     * Optional updated description of the parameter.
     */
    @Schema(description = "Optional updated description of what the parameter controls",
            example = "Maximum number of attempts allowed for practical and theoretical challenges")
    private String description;

    /**
     * New value. Free JSON (number, text, array or object); it cannot be null.
     */
    @NotNull(message = "Value is mandatory")
    @Schema(description = "New value. Free JSON shape; cannot be null", example = "3")
    private Object value;

    /**
     * Reason for the change. Optional: the admin decides whether to type one.
     * A blank or omitted reason is stored as an empty string, never as null.
     */
    @Size(max = REASON_MAX_LENGTH, message = "Reason must contain at most {max} characters")
    @Schema(description = "Reason for the change. Optional; stored as an empty string when omitted. "
            + "At most " + REASON_MAX_LENGTH + " characters, counted before trimming",
            example = "Adjusted after sprint 1 faculty meeting")
    private String reason;

    /**
     * Compatibility constructor for tests and callers passing (value, reason).
     *
     * @param newValue new parameter value
     * @param changeReason change rationale
     */
    public UpdateParameterRequestDto(Object newValue, String changeReason) {
        this.value = newValue;
        this.reason = changeReason;
    }
}
