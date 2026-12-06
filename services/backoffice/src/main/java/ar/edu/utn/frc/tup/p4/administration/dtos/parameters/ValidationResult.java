package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Result of the validation engine, returned without throwing (SL-02).
 * Formats validation feedback according to the T02 integration agreement.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Validation outcome containing success flag and errors list")
public class ValidationResult {

    /**
     * Whether the value satisfied all validation rules. It keeps the name of
     * the wire property, which the {@code valid()} factory shares on purpose.
     */
    @Schema(description = "True if value is valid, false otherwise", example = "true")
    @SuppressWarnings("PMD.AvoidFieldNameMatchingMethodName")
    private boolean valid;

    /**
     * List of validation error items when valid is false.
     */
    @Schema(description = "List of validation errors if any")
    @Builder.Default
    private List<ValidationError> errors = new ArrayList<>();

    /**
     * Global parameter version against which the validation was evaluated.
     */
    @Schema(description = "Global version used for evaluation", example = "4")
    @JsonProperty("global_version")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer globalVersion;

    /**
     * Factory method for successful validation.
     *
     * @return valid result without errors
     */
    public static ValidationResult valid() {
        return ValidationResult.builder()
                .valid(true)
                .errors(Collections.emptyList())
                .build();
    }

    /**
     * Factory method for successful validation with version.
     *
     * @param globalVersion global version number
     * @return valid result with version
     */
    public static ValidationResult valid(Integer globalVersion) {
        return ValidationResult.builder()
                .valid(true)
                .errors(Collections.emptyList())
                .globalVersion(globalVersion)
                .build();
    }

    /**
     * Factory method for failed validation.
     *
     * @param errors list of errors
     * @return invalid result with errors
     */
    public static ValidationResult invalid(List<ValidationError> errors) {
        return ValidationResult.builder()
                .valid(false)
                .errors(errors != null ? errors : Collections.emptyList())
                .build();
    }

    /**
     * Factory method for failed validation with version.
     *
     * @param errors list of errors
     * @param globalVersion global version number
     * @return invalid result with errors and version
     */
    public static ValidationResult invalid(List<ValidationError> errors, Integer globalVersion) {
        return ValidationResult.builder()
                .valid(false)
                .errors(errors != null ? errors : Collections.emptyList())
                .globalVersion(globalVersion)
                .build();
    }

    /**
     * Factory method for single-error failure.
     *
     * @param error single error
     * @return invalid result
     */
    public static ValidationResult invalid(ValidationError error) {
        List<ValidationError> list = new ArrayList<>();
        if (error != null) {
            list.add(error);
        }
        return invalid(list);
    }
}
