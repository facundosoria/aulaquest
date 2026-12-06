package ar.edu.utn.frc.tup.p4.dtos.external;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Result returned by Backoffice for a candidate cohort override. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BackofficeParameterValidationResponse {

    private boolean valid;
    private List<ValidationError> errors = List.of();

    @JsonProperty("global_version")
    private Integer globalVersion;

    public BackofficeParameterValidationResponse() {
        // Jackson constructor.
    }

    public boolean isValid() {
        return valid;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public List<ValidationError> getErrors() {
        return errors;
    }

    public void setErrors(List<ValidationError> errors) {
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public Integer getGlobalVersion() {
        return globalVersion;
    }

    public void setGlobalVersion(Integer globalVersion) {
        this.globalVersion = globalVersion;
    }

    /** Validation error returned by Backoffice. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ValidationError {
        private String field;
        private String message;

        public ValidationError() {
            // Jackson constructor.
        }

        public String getField() {
            return field;
        }

        public void setField(String field) {
            this.field = field;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }
    }
}
