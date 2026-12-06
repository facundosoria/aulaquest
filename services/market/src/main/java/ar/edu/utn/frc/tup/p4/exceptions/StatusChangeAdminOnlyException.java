package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.security.access.AccessDeniedException;

import java.util.Map;

/**
 * Raised when a non-administrative principal tries to change an item status
 * (US-096). Stays an {@link AccessDeniedException} so it keeps the
 * {@code access-denied} problem, and adds the specific code (US-9515).
 */
public class StatusChangeAdminOnlyException extends AccessDeniedException implements CodedError {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Params of every instance: the role the operation requires. */
    private static final Map<String, Object> REQUIRED_ROLE_PARAMS = MarketException.params("requiredRole", "ADMIN");

    /**
     * Builds the denial.
     *
     * @param message explanatory message, logged only
     */
    public StatusChangeAdminOnlyException(String message) {
        super(message);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public MarketErrorCode getCode() {
        return MarketErrorCode.MARKET_STATUS_CHANGE_ADMIN_ONLY;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, Object> getParams() {
        return REQUIRED_ROLE_PARAMS;
    }
}
