package com.utn.socialnotifications.chat.web;

import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Base of the chat and appeal refusals that already know their error contract: the HTTP status, the
 * {@code code} and the {@code params}. The message stays a human sentence without identifiers; ids
 * travel in {@code params}.
 */
@SuppressWarnings("PMD.CommentSize")
public class ChatException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Status the refusal is answered with. */
    private final HttpStatus httpStatus;

    /** Contract code. */
    private final NotificationsErrorCode errorCode;

    /** Variable data, camelCase keys. */
    private final Map<String, Object> values = new LinkedHashMap<>();

    /** Per-field entries of a validation refusal. */
    private final List<Map<String, Object>> entries = new ArrayList<>();

    /**
     * Creates a refusal.
     *
     * @param status HTTP status.
     * @param code contract code.
     * @param message human sentence, without identifiers.
     * @param cause cause, may be {@code null}.
     */
    protected ChatException(final HttpStatus status, final NotificationsErrorCode code, final String message,
                            final Throwable cause) {
        super(message, cause);
        this.httpStatus = status;
        this.errorCode = code;
    }

    /**
     * Adds a param. {@code null} values are skipped; other values are written as text.
     *
     * @param name camelCase key.
     * @param value value, may be {@code null}.
     * @return this refusal.
     */
    protected final ChatException param(final String name, final Object value) {
        if (value != null) {
            values.put(name, value instanceof Number || value instanceof Iterable<?> ? value : value.toString());
        }
        return this;
    }

    /**
     * Adds a per-field entry.
     *
     * @param entry entry built with {@code FieldErrors.entry}.
     * @return this refusal.
     */
    protected final ChatException fieldError(final Map<String, Object> entry) {
        entries.add(entry);
        return this;
    }

    /**
     * Gets the HTTP status.
     *
     * @return status.
     */
    public HttpStatus status() {
        return httpStatus;
    }

    /**
     * Gets the contract code.
     *
     * @return code.
     */
    public NotificationsErrorCode code() {
        return errorCode;
    }

    /**
     * Gets the params.
     *
     * @return immutable copy.
     */
    public Map<String, Object> params() {
        return Map.copyOf(values);
    }

    /**
     * Gets the per-field entries.
     *
     * @return immutable copy.
     */
    public List<Map<String, Object>> errors() {
        return List.copyOf(entries);
    }
}
