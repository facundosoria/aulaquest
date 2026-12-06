package ar.edu.utn.frc.tup.p4.administration.services.strategies;

/**
 * Standard stable error codes for parameter value validations (SL-02).
 */
public final class ValidationErrorCode {

    /** Value is outside of the declared min/max boundaries. */
    public static final String OUT_OF_RANGE = "OUT_OF_RANGE";

    /** Value does not match the expected data type. */
    public static final String WRONG_TYPE = "WRONG_TYPE";

    /** Numeric value has decimal fraction when an integer was required. */
    public static final String NOT_WHOLE_NUMBER = "NOT_WHOLE_NUMBER";

    /** Text value is blank or empty when not permitted. */
    public static final String EMPTY_VALUE = "EMPTY_VALUE";

    /** Object value has an invalid shape, broken relation or invalid property count. */
    public static final String INVALID_STRUCTURE = "INVALID_STRUCTURE";

    /** Object is missing one or more required keys. */
    public static final String REQUIRED_FIELD_MISSING = "REQUIRED_FIELD_MISSING";

    /** Value passes the definition but breaks a domain rule of its key. */
    public static final String RULE_VIOLATION = "RULE_VIOLATION";

    /** Value breaks a business rule of its key: the PUT answers 422. */
    public static final String BUSINESS_RULE_VIOLATION = "BUSINESS_RULE_VIOLATION";

    private ValidationErrorCode() {
    }
}
