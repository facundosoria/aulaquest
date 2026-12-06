package ar.edu.utn.frc.tup.p4.common.dtos;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * OpenAPI model of the ProblemDetail and extensions emitted by the global handler.
 * The handler still builds and serializes the actual HTTP response.
 */
@Getter
@NoArgsConstructor
@Schema(description = "RFC 9457 problem details with Backoffice error extensions")
public class BackofficeProblemSchema {

    /** Problem type URI. */
    private URI type;

    /** Human-readable problem title. */
    private String title;

    /** HTTP status. */
    private int status;

    /** Description of the current occurrence. */
    private String detail;

    /** Request URI for the occurrence. */
    private URI instance;

    /** Machine-readable Backoffice error code. */
    private String code;

    /** Error parameters. */
    private Map<String, Object> params;

    /** Per-field validation errors, if any. */
    private List<Map<String, Object>> errors;

    /** ISO-8601 timestamp. */
    @Schema(format = "date-time")
    private String timestamp;

    /** Legacy HTTP error name. */
    private String error;

    /** Legacy copy of the problem detail. */
    private String message;
}
