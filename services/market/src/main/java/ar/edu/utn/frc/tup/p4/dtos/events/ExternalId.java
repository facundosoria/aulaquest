package ar.edu.utn.frc.tup.p4.dtos.events;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Rules of the identifiers Mercado sends to Accounting (US-6268 T03).
 * Accounting accepts {@code studentId}, {@code courseId} and {@code orderId}
 * of at most 36 characters, the length of a canonical UUID, and sends any
 * longer one to its DLT. The {@code orderId} is the order's canonical
 * {@code orderRef} UUID, the same in {@code HOLD_CREATE_REQUESTED} and
 * {@code LIFE_PURCHASE_CONFIRMED}: with it, Accounting links the life credit
 * to the {@code DIRECT_PURCHASE_DEBIT} of the same order, which is what lets a
 * debit be found if it must be reverted.
 */
public final class ExternalId {

    /**
     * Maximum length Accounting accepts, the length of a canonical UUID.
     */
    public static final int MAX_LENGTH = 36;

    /**
     * Canonical UUID form, 8-4-4-4-12 hexadecimal digits in either case:
     * what Roadmap parses the student and cohort of {@code CHEST_XP_CREDIT}
     * as (DEC-033).
     */
    private static final Pattern UUID_FORM =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    /**
     * Utility class, never instantiated.
     */
    private ExternalId() {
    }

    /**
     * Validates an order identifier sent to Accounting.
     *
     * @param orderId the identifier to validate
     * @return the same identifier
     * @throws NullPointerException if {@code orderId} is null
     * @throws IllegalArgumentException if {@code orderId} is blank or longer
     *         than {@link #MAX_LENGTH}
     */
    public static String requireOrderId(String orderId) {
        return require("orderId", orderId);
    }

    /**
     * Validates an identifier sent to Accounting.
     *
     * @param field wire name of the field, for the error message
     * @param value the identifier to validate
     * @return the same identifier
     * @throws NullPointerException if {@code value} is null
     * @throws IllegalArgumentException if {@code value} is blank or longer
     *         than {@link #MAX_LENGTH}
     */
    public static String require(String field, String value) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        if (!fits(value)) {
            throw new IllegalArgumentException(field + " must be at most " + MAX_LENGTH + " characters");
        }
        return value;
    }

    /**
     * Tells whether a value fits Accounting's limit.
     *
     * @param value the identifier, may be null
     * @return {@code true} when non-null and at most {@link #MAX_LENGTH}
     *     characters
     */
    public static boolean fits(String value) {
        return value != null && value.length() <= MAX_LENGTH;
    }

    /**
     * Validates an identifier that the consumer parses as a UUID.
     *
     * @param field wire name of the field, for the error message
     * @param value the identifier to validate
     * @return the same identifier
     * @throws NullPointerException if {@code value} is null
     * @throws IllegalArgumentException if {@code value} is not a canonical
     *         UUID
     */
    public static String requireUuid(String field, String value) {
        Objects.requireNonNull(value, field + " must not be null");
        if (!isUuid(value)) {
            throw new IllegalArgumentException(field + " must be a UUID");
        }
        return value;
    }

    /**
     * Tells whether a value is a canonical UUID (8-4-4-4-12 hexadecimal
     * digits, 36 characters).
     *
     * @param value the identifier, may be null
     * @return {@code true} when non-null and in canonical UUID form
     */
    public static boolean isUuid(String value) {
        return value != null && UUID_FORM.matcher(value).matches();
    }
}
