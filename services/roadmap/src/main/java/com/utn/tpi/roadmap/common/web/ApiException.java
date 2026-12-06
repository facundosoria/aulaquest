package com.utn.tpi.roadmap.common.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/**
 * Error de negocio en formato Problem Details (RFC 7807/9457).
 * El texto sale de messages.properties con la clave {@code error.code}.
 */
public class ApiException extends ErrorResponseException {

    private static final long serialVersionUID = 1L;

    /** Clave del mensaje, sin el prefijo {@code error.}. */
    private final String messageKey;

    /** Argumentos del mensaje para parametrizar el error. */
    private final Object[] args;

    /**
     * Crea el error.
     * @param status código HTTP
     * @param code clave del mensaje, sin el prefijo {@code error.}
     * @param messageArgs argumentos del mensaje
     */
    public ApiException(HttpStatus status, String code, Object... messageArgs) {
        super(status, ProblemDetail.forStatus(status), null, "error." + code, messageArgs);
        this.messageKey = code;
        this.args = messageArgs == null ? new Object[0] : messageArgs.clone();
    }

    /**
     * Crea el error conservando la causa original.
     * @param status código HTTP
     * @param cause error que lo originó
     * @param code clave del mensaje, sin el prefijo {@code error.}
     * @param messageArgs argumentos del mensaje
     */
    public ApiException(HttpStatus status, Throwable cause, String code, Object... messageArgs) {
        super(status, ProblemDetail.forStatus(status), cause, "error." + code, messageArgs);
        this.messageKey = code;
        this.args = messageArgs == null ? new Object[0] : messageArgs.clone();
    }

    /**
     * @return clave del mensaje sin prefijo
     */
    public String getMessageKey() {
        return messageKey;
    }

    /**
     * @return copia de los argumentos del mensaje
     */
    public Object[] getArgs() {
        return args.clone();
    }
}
