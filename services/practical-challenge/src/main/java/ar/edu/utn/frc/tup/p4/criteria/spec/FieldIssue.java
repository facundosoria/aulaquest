package ar.edu.utn.frc.tup.p4.criteria.spec;

import java.util.Map;

/**
 * A problem or a warning found in a rubric document, located by the path of the field.
 *
 * @param path path of the field, such as {@code criteria.items[2].params.max_lines}
 * @param code stable code
 * @param message explanation, in Spanish
 * @param params machine-readable details, such as the available ids
 */
@SuppressWarnings("PMD.CommentSize")
public record FieldIssue(String path, IssueCode code, String message, Map<String, Object> params) {
}
