package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import jakarta.validation.ConstraintViolation;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Turns Bean Validation and Jackson binding failures into coded
 * {@code errors[]} entries (US-9515): one {@code VALIDATION_*} code per
 * constraint, with {@code min}/{@code max}/{@code allowed} in {@code params}
 * and never the rejected value. {@code field} and {@code message} keep the
 * values the frontend reads today.
 */
final class FieldErrorMapper {

    /**
     * Class-level boolean checks whose violation has its own business code.
     */
    private static final Map<String, MarketErrorCode> FIELD_OVERRIDES =
            Map.of("stockSelectionValid", MarketErrorCode.MARKET_STOCK_MODE_EXCLUSIVE,
                    "finalPhaseValid", MarketErrorCode.MARKET_AUCTION_FINAL_PHASE_INVALID,
                    "minIncrementValid", MarketErrorCode.MARKET_AUCTION_MIN_INCREMENT_INVALID,
                    "rebidAfterWithdrawalValid", MarketErrorCode.MARKET_AUCTION_REBID_AFTER_WITHDRAWAL_INVALID);

    /**
     * Word separator of snake_case wire names.
     */
    private static final char SNAKE_SEPARATOR = '_';

    /**
     * Message of a body field whose JSON value has the wrong type.
     */
    private static final String INVALID_FORMAT_MESSAGE = "El valor no tiene el formato esperado.";

    /**
     * Message of a body field whose JSON value is not an accepted literal.
     */
    private static final String INVALID_VALUE_MESSAGE = "El valor no es uno de los valores admitidos.";

    /**
     * Constraint attribute holding a bound.
     */
    private static final String VALUE = "value";

    /**
     * Params key of a lower bound.
     */
    private static final String MIN = "min";

    /**
     * Params key of an upper bound.
     */
    private static final String MAX = "max";

    /**
     * Utility class, not instantiable.
     */
    private FieldErrorMapper() {
    }

    /**
     * Maps every field and global error of a binding result, in order.
     *
     * @param bindingResult failed binding result
     * @return coded field errors
     */
    static List<FieldErrorApi> fromBindingResult(BindingResult bindingResult) {
        List<FieldErrorApi> errors = new ArrayList<>();
        for (FieldError fieldError : bindingResult.getFieldErrors()) {
            errors.add(toFieldError(fieldError.getField(), fieldError));
        }
        for (ObjectError globalError : bindingResult.getGlobalErrors()) {
            errors.add(toFieldError(globalError.getObjectName(), globalError));
        }
        return errors;
    }

    /**
     * Maps one Jackson binding failure to a field error, when it points to a
     * field. Wire names are reported in camelCase, like Bean Validation ones.
     *
     * @param cause most specific cause of the unreadable body
     * @return the field errors, empty when no field can be named
     */
    static List<FieldErrorApi> fromJackson(Throwable cause) {
        if (!(cause instanceof MismatchedInputException mismatch) || mismatch.getPath().isEmpty()) {
            return List.of();
        }
        String field = mismatch.getPath().stream()
                .map(JacksonException.Reference::getPropertyName)
                .filter(Objects::nonNull)
                .map(FieldErrorMapper::toCamelCase)
                .collect(Collectors.joining("."));
        if (field.isEmpty()) {
            return List.of();
        }
        Class<?> target = mismatch.getTargetType();
        if (mismatch instanceof InvalidFormatException && target != null && target.isEnum()) {
            List<String> allowed = Arrays.stream(target.getEnumConstants()).map(String::valueOf).toList();
            return List.of(FieldErrorApi.of(field, INVALID_VALUE_MESSAGE, MarketErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("allowed", allowed)));
        }
        return List.of(FieldErrorApi.of(field, INVALID_FORMAT_MESSAGE, MarketErrorCode.VALIDATION_INVALID_FORMAT));
    }

    /**
     * Converts a snake_case wire name to camelCase.
     *
     * @param name wire name
     * @return camelCase name
     */
    static String toCamelCase(String name) {
        StringBuilder camel = new StringBuilder(name.length());
        boolean upper = false;
        for (char c : name.toCharArray()) {
            if (c == SNAKE_SEPARATOR) {
                upper = true;
            } else {
                camel.append(upper ? Character.toUpperCase(c) : c);
                upper = false;
            }
        }
        return camel.toString();
    }

    /**
     * Maps one binding error to a coded entry.
     *
     * @param field reported field path
     * @param error binding error
     * @return coded field error
     */
    private static FieldErrorApi toFieldError(String field, ObjectError error) {
        MarketErrorCode override = FIELD_OVERRIDES.get(field);
        if (override != null) {
            return FieldErrorApi.of(field, error.getDefaultMessage(), override);
        }
        Map<String, Object> attributes = error.contains(ConstraintViolation.class)
                ? error.unwrap(ConstraintViolation.class).getConstraintDescriptor().getAttributes()
                : Map.of();
        Object rejected = error instanceof FieldError fieldError ? fieldError.getRejectedValue() : null;
        String constraint = error.getCode() == null ? "" : error.getCode();
        return switch (constraint) {
            case "NotNull", "NotBlank", "NotEmpty", "ValidOfferConfiguration" ->
                    FieldErrorApi.of(field, error.getDefaultMessage(), MarketErrorCode.VALIDATION_REQUIRED);
            case "Size" -> sizeError(field, error.getDefaultMessage(), attributes, rejected);
            case "Min", "DecimalMin" -> FieldErrorApi.of(field, error.getDefaultMessage(),
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE, MarketException.params(MIN, attributes.get(VALUE)));
            case "Max", "DecimalMax" -> FieldErrorApi.of(field, error.getDefaultMessage(),
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE, MarketException.params(MAX, attributes.get(VALUE)));
            case "Positive" -> FieldErrorApi.of(field, error.getDefaultMessage(),
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE, MarketException.params(MIN, isIntegral(rejected) ? 1 : null));
            case "PositiveOrZero" -> FieldErrorApi.of(field, error.getDefaultMessage(),
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE, MarketException.params(MIN, 0));
            case "Pattern", "Email", "Digits", "typeMismatch" ->
                    FieldErrorApi.of(field, error.getDefaultMessage(), MarketErrorCode.VALIDATION_INVALID_FORMAT);
            default -> FieldErrorApi.of(field, error.getDefaultMessage(), MarketErrorCode.VALIDATION_INVALID_VALUE);
        };
    }

    /**
     * Maps a {@code @Size} violation to too short or too long.
     *
     * @param field reported field path
     * @param message violation message
     * @param attributes constraint attributes
     * @param rejected rejected value, only measured
     * @return coded field error
     */
    private static FieldErrorApi sizeError(String field, String message, Map<String, Object> attributes,
                                           Object rejected) {
        Object max = attributes.get(MAX);
        int length = lengthOf(rejected);
        if (max instanceof Integer maxValue && length > maxValue) {
            return FieldErrorApi.of(field, message, MarketErrorCode.VALIDATION_TOO_LONG, MarketException.params(MAX, max));
        }
        return FieldErrorApi.of(field, message, MarketErrorCode.VALIDATION_TOO_SHORT,
                MarketException.params(MIN, attributes.get(MIN)));
    }

    /**
     * Measures a sized value.
     *
     * @param value string, collection, map or array
     * @return its length, 0 when not measurable
     */
    private static int lengthOf(Object value) {
        if (value instanceof CharSequence text) {
            return text.length();
        }
        if (value instanceof Collection<?> collection) {
            return collection.size();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        if (value instanceof Object[] array) {
            return array.length;
        }
        return 0;
    }

    /**
     * Tells whether a number has no fraction, so {@code @Positive} means 1.
     *
     * @param value rejected value
     * @return true for integral boxed numbers
     */
    private static boolean isIntegral(Object value) {
        return value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte;
    }
}
