package ar.edu.utn.frc.tup.p4.services.attendance;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * A business rule of the attendance module that the request breaks. Besides the
 * HTTP status it carries a stable machine-readable code the front can rely on.
 */
public class AttendanceRuleException extends ResponseStatusException {

    private static final long serialVersionUID = 1L;

    /** Stable machine-readable code of the broken rule. */
    private final String code;

    /**
     * Creates the exception.
     *
     * @param status HTTP status reported to the caller
     * @param ruleCode stable machine-readable code
     * @param message human-readable explanation, in English
     */
    public AttendanceRuleException(HttpStatus status, String ruleCode, String message) {
        super(status, message);
        this.code = ruleCode;
    }

    /**
     * Stable code of the broken rule.
     *
     * @return the machine-readable code
     */
    public String getCode() {
        return code;
    }
}
