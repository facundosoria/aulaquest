package ar.edu.utn.frc.tup.p4.exceptions;

import java.util.Map;

/**
 * Exposes the stable code and the message params of a failure (US-9515).
 * Implemented by {@link MarketException} and by the exceptions that must
 * keep another superclass, such as Spring Security's access denied.
 */
public interface CodedError {

    /**
     * Returns the stable error code.
     *
     * @return error code
     */
    MarketErrorCode getCode();

    /**
     * Returns the variable data of the message, keyed in camelCase.
     *
     * @return params, never null
     */
    Map<String, Object> getParams();

    /**
     * Returns the code of a failure, or a fallback when it is not coded.
     *
     * @param failure any failure
     * @param fallback code of an uncoded failure
     * @return the failure's own code, or {@code fallback}
     */
    static MarketErrorCode codeOr(Throwable failure, MarketErrorCode fallback) {
        return failure instanceof CodedError coded ? coded.getCode() : fallback;
    }

    /**
     * Returns the params of a failure, empty when it is not coded.
     *
     * @param failure any failure
     * @return the failure's params, never null
     */
    static Map<String, Object> paramsOf(Throwable failure) {
        return failure instanceof CodedError coded ? coded.getParams() : Map.of();
    }
}
