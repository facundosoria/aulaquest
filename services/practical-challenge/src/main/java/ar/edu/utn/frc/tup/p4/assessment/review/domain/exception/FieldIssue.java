package ar.edu.utn.frc.tup.p4.assessment.review.domain.exception;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.util.Map;

/**
 * One rejected field of a code comment, reported in the {@code errors[]} of the answer.
 *
 * @param field the field name as it travels on the wire, in snake_case
 * @param code the stable validation code
 * @param params the limits the value broke, if any
 */
@SuppressWarnings("PMD.CommentSize")
public record FieldIssue(String field, PracticalErrorCode code, Map<String, Object> params) {
}
