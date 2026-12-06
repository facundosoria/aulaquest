package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.configs.filters.RequestLogFilter;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * Single builder of Mercado's RFC 9457 error body (US-9515), shared by the
 * controller advice and the Spring Security entry points so every 4xx/5xx
 * carries {@code code}, {@code params}, {@code errors}, {@code request_id}
 * and a zoned {@code timestamp}.
 */
public final class ErrorApiFactory {

    /**
     * RFC 9457 problem+json media type.
     */
    public static final MediaType PROBLEM_JSON_MEDIA_TYPE = MediaType.parseMediaType("application/problem+json");

    /**
     * Base URI prefix for standard platform errors as per API Gateway contract.
     */
    public static final String ERROR_TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    /**
     * Header carrying the correlation id when the MDC has none.
     */
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    /**
     * Utility class, not instantiable.
     */
    private ErrorApiFactory() {
    }

    /**
     * Builds a problem body without field errors.
     *
     * @param typeSlug relative error type slug
     * @param status HTTP status
     * @param code stable error code
     * @param params variable data of the message, may be null
     * @param detail human-readable explanation
     * @param request current HTTP request, may be null
     * @return populated body
     */
    public static ErrorApi build(String typeSlug, HttpStatus status, MarketErrorCode code, Map<String, Object> params,
                                 String detail, HttpServletRequest request) {
        return build(typeSlug, status, code, params, detail, request, List.of());
    }

    /**
     * Builds a problem body. {@code code}, {@code params} ({@code {}}) and
     * {@code errors} ({@code []}) are always present; {@code timestamp} is
     * a UTC instant with zone.
     *
     * @param typeSlug relative error type slug
     * @param status HTTP status
     * @param code stable error code
     * @param params variable data of the message, may be null
     * @param detail human-readable explanation
     * @param request current HTTP request, may be null
     * @param errors field-level errors, may be null
     * @return populated body
     */
    public static ErrorApi build(String typeSlug, HttpStatus status, MarketErrorCode code, Map<String, Object> params,
                                 String detail, HttpServletRequest request, List<FieldErrorApi> errors) {
        String requestId = MDC.get(RequestLogFilter.MDC_REQUEST_ID_KEY);
        if (requestId == null && request != null) {
            requestId = request.getHeader(REQUEST_ID_HEADER);
        }
        return ErrorApi.builder()
                .type(ERROR_TYPE_PREFIX + typeSlug)
                .title(status.getReasonPhrase())
                .status(status.value())
                .detail(detail)
                .instance(request != null ? request.getRequestURI() : null)
                .requestId(requestId)
                .timestamp(Instant.now().truncatedTo(ChronoUnit.SECONDS).toString())
                .error(status.getReasonPhrase())
                .message(detail)
                .code(code)
                .params(params == null ? Map.of() : params)
                .errors(errors == null ? List.of() : errors)
                .build();
    }
}
