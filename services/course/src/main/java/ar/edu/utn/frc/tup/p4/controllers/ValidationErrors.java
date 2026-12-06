package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorDto;
import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorCodeDto;
import jakarta.validation.ConstraintViolation;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Turns Bean Validation failures into the two shapes the contract answers with:
 * the single {@code detail} message that joins every offending member, and the
 * structured {@code errors} list of {@code field, code, params, message} entries.
 *
 * <p>{@link ConstraintAnalyzer} resolves the code and the params of each
 * violation, so the body path and the query/path parameter path answer with the
 * same vocabulary for the same broken rule.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ValidationErrors {

    /** Separator placed between the offending member and its violation. */
    private static final String MEMBER_SEPARATOR = ": ";

    /** Separator used to join several violations into a single message. */
    private static final String VIOLATION_SEPARATOR = "; ";

    /** Message used when no violation detail is available. */
    private static final String GENERIC_VIOLATION = "Invalid parameter";

    private ValidationErrors() {
    }

    /**
     * Joins every body violation into the single detail message.
     *
     * @param errors body violations, sorted by offending member
     * @return one {@code member: violation} per entry, joined together
     */
    public static String joinedErrors(List<ObjectError> errors) {
        return errors.isEmpty() ? GENERIC_VIOLATION : errors.stream()
                .map(error -> nameOf(error) + MEMBER_SEPARATOR + error.getDefaultMessage())
                .collect(Collectors.joining(VIOLATION_SEPARATOR));
    }

    /**
     * Joins every parameter violation into the single detail message.
     *
     * @param violations parameter violations, sorted by property path
     * @return one {@code path: violation} per entry, joined together
     */
    public static String joinedViolations(List<ConstraintViolation<?>> violations) {
        return violations.isEmpty() ? GENERIC_VIOLATION : violations.stream()
                .map(violation -> violation.getPropertyPath() + MEMBER_SEPARATOR + violation.getMessage())
                .collect(Collectors.joining(VIOLATION_SEPARATOR));
    }

    /**
     * Turns body violations into the structured {@code errors} list. The
     * violation Spring keeps behind each error supplies the constraint
     * attributes, so a body failure reports the same {@code params} a query or
     * path parameter failure reports.
     *
     * @param errors body violations, sorted by offending member
     * @return one {@code field, code, params, message} entry per violation
     */
    public static List<FieldValidationErrorDto> fieldErrors(List<ObjectError> errors) {
        List<FieldValidationErrorDto> entries = new ArrayList<>(errors.size());
        for (ObjectError error : errors) {
            ConstraintViolation<?> violation = ConstraintAnalyzer.violationOf(error);
            String message = error.getDefaultMessage();
            entries.add(fieldEntry(nameOf(error), ConstraintAnalyzer.codeFor(error.getCode(), violation),
                    ConstraintAnalyzer.paramsFor(violation), message == null ? GENERIC_VIOLATION : message));
        }
        return entries;
    }

    /**
     * Turns parameter violations into the structured {@code errors} list.
     *
     * @param violations parameter violations, sorted by property path
     * @return one {@code field, code, params, message} entry per violation
     */
    public static List<FieldValidationErrorDto> violationFieldErrors(List<ConstraintViolation<?>> violations) {
        List<FieldValidationErrorDto> entries = new ArrayList<>(violations.size());
        for (ConstraintViolation<?> violation : violations) {
            String constraint = violation.getConstraintDescriptor().getAnnotation()
                    .annotationType().getSimpleName();
            entries.add(fieldEntry(violation.getPropertyPath().toString(),
                    ConstraintAnalyzer.codeFor(constraint, violation),
                    ConstraintAnalyzer.paramsFor(violation), violation.getMessage()));
        }
        return entries;
    }

    /**
     * Names the offending member of a body violation, falling back to the
     * object name for errors that are not bound to a single field.
     *
     * @param error the body violation
     * @return the offending field name
     */
    public static String nameOf(ObjectError error) {
        return error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName();
    }

    private static FieldValidationErrorDto fieldEntry(String field, FieldValidationErrorCodeDto code,
            Map<String, Object> params, String message) {
        return new FieldValidationErrorDto()
                .field(field)
                .code(code)
                .params(params)
                .message(message);
    }
}
