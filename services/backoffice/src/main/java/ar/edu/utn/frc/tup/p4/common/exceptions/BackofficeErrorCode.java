package ar.edu.utn.frc.tup.p4.common.exceptions;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.http.HttpStatus;

/**
 * Standard error codes catalog for Backoffice service (RFC 9457).
 */
@Schema(description = "Standard domain error code for frontend i18n mapping",
        example = "BACKOFFICE_PARAMETER_NOT_FOUND")
public enum BackofficeErrorCode {

    // --- Platform Generic Error Codes ---
    /** Validation error code. */
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "Validation error"),
    /** Bad request error code. */
    BAD_REQUEST(HttpStatus.BAD_REQUEST, "Bad request"),
    /** Unauthenticated client error code. */
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Missing or invalid credentials"),
    /** Forbidden access error code. */
    FORBIDDEN(HttpStatus.FORBIDDEN, "Access denied"),
    /** Organization context is required for a tenant-owned route. */
    ORGANIZATION_REQUIRED(HttpStatus.FORBIDDEN, "Organization context is required"),
    /** Organization context disagrees with an asserted query parameter. */
    ORGANIZATION_MISMATCH(HttpStatus.FORBIDDEN, "Organization context does not match"),
    /** Generic resource not found error code. */
    NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    /** API route not found error code. */
    ROUTE_NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    /** Method not allowed error code. */
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
    /** Media type not acceptable error code. */
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "Not acceptable"),
    /** Generic state conflict error code. */
    CONFLICT(HttpStatus.CONFLICT, "Conflict"),
    /** Payload too large error code. */
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "Payload too large"),
    /** Unsupported media type error code. */
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type"),
    /** Rate limited error code. */
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),
    /** Internal server error code. */
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error"),
    /** Bad gateway error code. */
    BAD_GATEWAY(HttpStatus.BAD_GATEWAY, "Bad gateway"),
    /** Service unavailable error code. */
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Service unavailable"),
    /** Gateway timeout error code. */
    TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "Gateway timeout"),

    // --- Field Validation Error Codes ---
    /** Field required error code. */
    VALIDATION_REQUIRED(HttpStatus.BAD_REQUEST, "Required field is missing"),
    /** Field value too short error code. */
    VALIDATION_TOO_SHORT(HttpStatus.BAD_REQUEST, "Value is too short"),
    /** Field value too long error code. */
    VALIDATION_TOO_LONG(HttpStatus.BAD_REQUEST, "Value is too long"),
    /** Field value out of range error code. */
    VALIDATION_OUT_OF_RANGE(HttpStatus.BAD_REQUEST, "Value is out of range"),
    /** Field value invalid format error code. */
    VALIDATION_INVALID_FORMAT(HttpStatus.BAD_REQUEST, "Value format is invalid"),
    /** Field value invalid error code. */
    VALIDATION_INVALID_VALUE(HttpStatus.BAD_REQUEST, "Value is invalid"),
    /** Field value duplicate error code. */
    VALIDATION_DUPLICATE(HttpStatus.BAD_REQUEST, "Duplicate value"),
    /** Request does not match the declared parameter capability. */
    CAPABILITY_MISMATCH(HttpStatus.BAD_REQUEST, "Parameter capability mismatch"),

    // --- Domain: Global and Course Parameters ---
    /** Parameter not found error code. */
    BACKOFFICE_PARAMETER_NOT_FOUND(HttpStatus.NOT_FOUND, "Parameter not found"),
    /** Parameter value invalid format error code. */
    BACKOFFICE_PARAMETER_VALUE_INVALID_FORMAT(HttpStatus.BAD_REQUEST, "Invalid parameter value format"),
    /** Parameter value out of range error code. */
    BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE(HttpStatus.BAD_REQUEST, "Parameter value out of range"),
    /** Parameter value required error code. */
    BACKOFFICE_PARAMETER_VALUE_REQUIRED(HttpStatus.BAD_REQUEST, "Parameter value required"),
    /** Parameter difficulties invalid error code. */
    BACKOFFICE_PARAMETER_DIFFICULTIES_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, "Difficulties configuration invalid"),
    /** Parameter XP not increasing error code. */
    BACKOFFICE_PARAMETER_XP_NOT_INCREASING(HttpStatus.UNPROCESSABLE_ENTITY, "XP values not increasing"),
    /** Parameter level curve invalid error code. */
    BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, "Level curve invalid"),

    // --- Domain: Alerts and Monitoring ---
    /** Alert threshold invalid error code. */
    BACKOFFICE_ALERT_THRESHOLD_INVALID(HttpStatus.BAD_REQUEST, "Alert threshold invalid"),
    /** Alert threshold immutable field error code. */
    BACKOFFICE_ALERT_THRESHOLD_IMMUTABLE_FIELD(HttpStatus.BAD_REQUEST, "Alert threshold field immutable"),
    /** Reserved course ID error code. */
    BACKOFFICE_COURSE_ID_RESERVED(HttpStatus.BAD_REQUEST, "Course id reserved"),
    /** Alert threshold duplicate error code. */
    BACKOFFICE_ALERT_THRESHOLD_DUPLICATE(HttpStatus.CONFLICT, "Alert threshold duplicate"),
    /** Alert threshold not found error code. */
    BACKOFFICE_ALERT_THRESHOLD_NOT_FOUND(HttpStatus.NOT_FOUND, "Alert threshold not found"),
    /** Alert not found error code. */
    BACKOFFICE_ALERT_NOT_FOUND(HttpStatus.NOT_FOUND, "Alert not found"),
    /** Course not found error code. */
    BACKOFFICE_COURSE_NOT_FOUND(HttpStatus.NOT_FOUND, "Course not found"),

    // --- Domain: Reporting and Exports ---
    /** Report metric required error code. */
    BACKOFFICE_REPORT_METRIC_REQUIRED(HttpStatus.BAD_REQUEST, "Report metric required"),
    /** Report grouping not allowed error code. */
    BACKOFFICE_REPORT_GROUPING_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "Report grouping not allowed"),
    /** Report grouping required error code. */
    BACKOFFICE_REPORT_GROUPING_REQUIRED(HttpStatus.BAD_REQUEST, "Report grouping required"),
    /** Report filter not allowed error code. */
    BACKOFFICE_REPORT_FILTER_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "Report filter not allowed"),
    /** Report period invalid error code. */
    BACKOFFICE_REPORT_PERIOD_INVALID(HttpStatus.BAD_REQUEST, "Report period invalid"),
    /** Report period too long error code. */
    BACKOFFICE_REPORT_PERIOD_TOO_LONG(HttpStatus.BAD_REQUEST, "Report period too long"),
    /** Report too large error code. */
    BACKOFFICE_REPORT_TOO_LARGE(HttpStatus.BAD_REQUEST, "Report too large"),
    /** Report source ambiguous error code. */
    BACKOFFICE_REPORT_SOURCE_AMBIGUOUS(HttpStatus.BAD_REQUEST, "Report source ambiguous"),
    /** Report template not found error code. */
    BACKOFFICE_REPORT_TEMPLATE_NOT_FOUND(HttpStatus.NOT_FOUND, "Report template not found"),
    /** Report template stale error code. */
    BACKOFFICE_REPORT_TEMPLATE_STALE(HttpStatus.BAD_REQUEST, "Report template stale"),
    /** Report template course mismatch error code. */
    BACKOFFICE_REPORT_TEMPLATE_COURSE_MISMATCH(HttpStatus.BAD_REQUEST, "Report template course mismatch"),
    /** Export job not found error code. */
    BACKOFFICE_EXPORT_NOT_FOUND(HttpStatus.NOT_FOUND, "Export job not found"),
    /** Export download expired error code. */
    BACKOFFICE_EXPORT_EXPIRED(HttpStatus.GONE, "Export link expired"),
    /** Export not ready error code. */
    BACKOFFICE_EXPORT_NOT_READY(HttpStatus.BAD_REQUEST, "Export job not ready"),
    /** Export request whose course differs from the course of its report definition. */
    BACKOFFICE_EXPORT_COURSE_MISMATCH(HttpStatus.BAD_REQUEST, "Export course mismatch"),
    /** Report definition sent with an export type that does not run a report. */
    BACKOFFICE_EXPORT_DEFINITION_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "Export definition not allowed"),
    /** Export of a report that has no rows to put in the file. */
    BACKOFFICE_EXPORT_NO_DATA(HttpStatus.UNPROCESSABLE_CONTENT, "Export has no data"),
    /** A registered cohort cannot be resolved for a complete platform report. */
    BACKOFFICE_EXPORT_COHORT_UNAVAILABLE(HttpStatus.CONFLICT, "A registered cohort is unavailable"),
    /** Export failed error code. */
    BACKOFFICE_EXPORT_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "Export job failed"),

    // --- Domain: Upstream Integrations ---
    /** LLM client not configured error code. */
    BACKOFFICE_LLM_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "LLM client not configured"),
    /** LLM request rejected error code. */
    BACKOFFICE_LLM_REJECTED(HttpStatus.BAD_REQUEST, "LLM request rejected"),
    /** LLM credentials rejected error code. */
    BACKOFFICE_LLM_CREDENTIALS_REJECTED(HttpStatus.BAD_GATEWAY, "LLM credentials rejected"),
    /** Calibration tolerance unreadable error code. */
    BACKOFFICE_CALIBRATION_TOLERANCE_UNREADABLE(HttpStatus.INTERNAL_SERVER_ERROR, "Calibration tolerance unreadable");

    /** Default HTTP status code. */
    private final HttpStatus httpStatus;

    /** Human-readable title of the error. */
    private final String title;

    /**
     * Constructs the error code entry.
     *
     * @param statusValue HTTP status code
     * @param titleText human-readable title
     */
    BackofficeErrorCode(HttpStatus statusValue, String titleText) {
        this.httpStatus = statusValue;
        this.title = titleText;
    }

    /**
     * Resolves the default HTTP status for this error.
     *
     * @return the associated HttpStatus
     */
    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    /**
     * Resolves the human-readable title for this error.
     *
     * @return the default title string
     */
    public String getTitle() {
        return title;
    }

    /**
     * Resolves a generic code from an HTTP status without magic numbers.
     *
     * @param status the HTTP status to resolve
     * @return the closest generic error code
     */
    public static BackofficeErrorCode fromHttpStatus(HttpStatus status) {
        if (status == null) {
            return INTERNAL_ERROR;
        }
        return switch (status) {
            case BAD_REQUEST -> BAD_REQUEST;
            case UNAUTHORIZED -> UNAUTHENTICATED;
            case FORBIDDEN -> FORBIDDEN;
            case NOT_FOUND -> NOT_FOUND;
            case METHOD_NOT_ALLOWED -> METHOD_NOT_ALLOWED;
            case NOT_ACCEPTABLE -> NOT_ACCEPTABLE;
            case CONFLICT -> CONFLICT;
            case PAYLOAD_TOO_LARGE -> PAYLOAD_TOO_LARGE;
            case UNSUPPORTED_MEDIA_TYPE -> UNSUPPORTED_MEDIA_TYPE;
            case UNPROCESSABLE_CONTENT, UNPROCESSABLE_ENTITY -> VALIDATION_ERROR;
            case TOO_MANY_REQUESTS -> RATE_LIMITED;
            case BAD_GATEWAY -> BAD_GATEWAY;
            case SERVICE_UNAVAILABLE -> SERVICE_UNAVAILABLE;
            case GATEWAY_TIMEOUT -> TIMEOUT;
            default -> status.is5xxServerError() ? INTERNAL_ERROR : BAD_REQUEST;
        };
    }
}
