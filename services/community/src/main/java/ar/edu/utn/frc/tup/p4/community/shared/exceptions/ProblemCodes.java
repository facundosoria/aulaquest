package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Maps the status of a framework error (the ones Spring MVC raises itself) to
 * the slug of its {@code type} and to its stable {@link ErrorCode}.
 */
final class ProblemCodes {

    private ProblemCodes() {
    }

    /**
     * Slug of the {@code type} of a framework error.
     *
     * @param status status the framework chose
     * @return one of the constants of {@link ErrorTypes}
     */
    static String slugOf(final HttpStatus status) {
        if (status.is5xxServerError()) {
            return ErrorTypes.INTERNAL_ERROR;
        }
        return switch (status) {
            case BAD_REQUEST -> ErrorTypes.BAD_REQUEST;
            case FORBIDDEN -> ErrorTypes.ACCESS_DENIED;
            case NOT_FOUND -> ErrorTypes.NOT_FOUND;
            case METHOD_NOT_ALLOWED -> ErrorTypes.METHOD_NOT_ALLOWED;
            case NOT_ACCEPTABLE -> ErrorTypes.NOT_ACCEPTABLE;
            case CONFLICT -> ErrorTypes.CONFLICT;
            case UNSUPPORTED_MEDIA_TYPE -> ErrorTypes.UNSUPPORTED_MEDIA_TYPE;
            case UNPROCESSABLE_CONTENT -> ErrorTypes.VALIDATION_FAILED;
            default -> ErrorTypes.BAD_REQUEST;
        };
    }

    /**
     * Stable code of a framework error.
     *
     * @param status status the framework chose
     * @return the code the front translates by
     */
    static ErrorCode codeOf(final HttpStatus status) {
        if (status.is5xxServerError()) {
            return ErrorCode.INTERNAL_ERROR;
        }
        return switch (status) {
            case FORBIDDEN -> ErrorCode.FORBIDDEN;
            case NOT_FOUND -> ErrorCode.NOT_FOUND;
            case METHOD_NOT_ALLOWED -> ErrorCode.METHOD_NOT_ALLOWED;
            case NOT_ACCEPTABLE -> ErrorCode.NOT_ACCEPTABLE;
            case CONFLICT -> ErrorCode.CONFLICT;
            case UNSUPPORTED_MEDIA_TYPE -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case UNPROCESSABLE_CONTENT -> ErrorCode.VALIDATION_ERROR;
            default -> ErrorCode.BAD_REQUEST;
        };
    }
}
