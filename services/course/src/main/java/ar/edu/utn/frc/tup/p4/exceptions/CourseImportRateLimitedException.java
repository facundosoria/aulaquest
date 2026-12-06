package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * 429 {@code COURSE_IMPORT_GITHUB_RATE_LIMITED}: GitHub limited the creation of a
 * GITHUB_REPO material of a course import. Retryable after {@code retry_after_seconds}.
 */
@SuppressWarnings("PMD.CommentSize")
public class CourseImportRateLimitedException extends CourseException {

    private static final long serialVersionUID = 1L;

    /** Seconds until GitHub accepts calls again. */
    private final long retryAfterSeconds;

    /**
     * @param seconds seconds until GitHub accepts calls again
     * @param detail English detail
     * @param cause original rate limit
     */
    public CourseImportRateLimitedException(long seconds, String detail, Throwable cause) {
        super(HttpStatus.TOO_MANY_REQUESTS, CourseErrorCodeDto.COURSE_IMPORT_GITHUB_RATE_LIMITED,
                Map.of("retry_after_seconds", seconds), detail, cause);
        this.retryAfterSeconds = seconds;
    }

    /**
     * @return seconds until GitHub accepts calls again
     */
    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
