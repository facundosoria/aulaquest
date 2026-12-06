package ar.edu.utn.frc.tup.p4.criteria.spec;

/**
 * Stable code of a problem found in a rubric document. The wire value is the name prefixed with
 * {@code RUBRIC_}; clients branch on it, never on the message.
 */
@SuppressWarnings("PMD.CommentSize")
public enum IssueCode {

    /** The text is not valid JSON or YAML, or it is too large or too deep. */
    UNREADABLE,

    /** A required field is missing. */
    REQUIRED,

    /** A field has the wrong type. */
    INVALID_TYPE,

    /** A number, a text or a list is outside its limits. */
    OUT_OF_RANGE,

    /** The field is not part of the closed schema. */
    UNKNOWN_FIELD,

    /** The value is not one of the accepted ones. */
    UNKNOWN_VALUE,

    /** The same criterion appears twice. */
    DUPLICATE,

    /** The weights do not add up to 100. */
    WEIGHTS_TOTAL,

    /** The criterion does not exist in the catalog. */
    UNKNOWN_CRITERION,

    /** The criterion has no such parameter. */
    UNKNOWN_PARAM,

    /** A parameter has a valid type and range but a value the criterion cannot use, such as a bad pattern. */
    INVALID_PARAM,

    /** The language is not served by this deployment. */
    LANGUAGE_UNSUPPORTED,

    /** A dimension carries weight but the language cannot produce it. */
    DIMENSION_NOT_APPLICABLE,

    /** A style check does not apply to the language. */
    STYLE_CHECK_NOT_APPLICABLE,

    /** The style weight is positive but no style check is selected. */
    STYLE_WITHOUT_CHECKS,

    /** The criterion does not apply to the language, so it is left out of the rubric. */
    CRITERION_NOT_APPLICABLE,

    /** The criterion covers only a part of its meaning in the language. */
    CRITERION_PARTIAL,

    /** The criteria block has weight but no enabled criterion applies to the language. */
    NO_APPLICABLE_CRITERION,

    /** The criteria are enabled but the block has no weight, so they do not count. */
    INERT_CRITERIA,

    /** Importance and exact weight were both given, or the exact weights leave nothing for the rest. */
    WEIGHT_CONFLICT,

    /** The component of a criterion is not in the composition of the challenge. */
    UNKNOWN_COMPONENT,

    /** The challenge has no composition, or the component could not be resolved. */
    COMPONENT_UNAVAILABLE,

    /** The criterion cannot be measured in the language of the component. */
    COMPONENT_CRITERION_NOT_APPLICABLE;

    /**
     * The wire value of the code.
     * @return {@code RUBRIC_} followed by the name
     */
    public String wire() {
        return "RUBRIC_" + name();
    }
}
