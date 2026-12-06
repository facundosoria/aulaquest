package ar.edu.utn.frc.tup.p4.administration.dtos.identity;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Query filters of the T01 audit history. Every field is optional; the
 * dates are ISO-8601 instants in UTC (Z) or with an explicit offset.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditQueryDto {

    /** Smallest page size accepted. */
    public static final int MIN_LIMIT = 1;

    /** Largest page size agreed with T01. */
    public static final int MAX_LIMIT = 100;

    /** Longest free text accepted. */
    public static final int MAX_TEXT_LENGTH = 100;

    /** Allowed sort values, any case; blank keeps the default order. */
    public static final String SORT_PATTERN =
            "^(?i)(\\s*|(occurred_at|entity_key|entity_name|actor_name|event_type|entity_type)(,(asc|desc))?)$";

    /** Audited resource, for example PAR-01. */
    @Schema(description = "Audited resource", example = "PAR-13")
    private String resource;

    /** Identifier of the actor who ran the operation. */
    @Schema(description = "Identifier of the actor who ran the operation")
    private String actorId;

    /**
     * Event types to filter by, any of them matches (S3-14). The parameter
     * can be repeated or carry the values separated by commas.
     */
    @ArraySchema(
            arraySchema = @Schema(description = "Event types to filter by, any of them matches; repeat the "
                    + "parameter or separate the values with commas"),
            schema = @Schema(example = "PARAMETER_CHANGED"))
    private List<String> eventType;

    /** Entity types to match, repeated or comma separated. */
    @ArraySchema(arraySchema = @Schema(description = "Entity types; repeat the parameter or use commas"),
            schema = @Schema(example = "GLOBAL_PARAMETER"))
    private List<String> entityType;

    /** Course associated with the audited action. */
    @Schema(description = "Course UUID; malformed UUIDs return 400")
    private UUID courseId;

    /** Lower bound of the time range. */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    @Schema(description = "Start of the time range (ISO-8601 instant)", example = "2026-09-26T00:00:00Z")
    private Instant from;

    /** Upper bound of the time range. */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    @Schema(description = "End of the time range (ISO-8601 instant)", example = "2026-09-27T23:59:59Z")
    private Instant to;

    /**
     * Free text, matched in part and ignoring case against the parameter key,
     * the stored entity label, actor name and reason.
     */
    @Size(max = MAX_TEXT_LENGTH, message = "q must have at most 100 characters")
    @Schema(description = "Free text matched in part, ignoring case, against the parameter key, "
            + "its historical label, actor name and reason", example = "umbral")
    private String q;

    /** Order of the rows: field and optional direction, separated by a comma. */
    @Pattern(regexp = SORT_PATTERN, message = "sort must be one of occurred_at, entity_key, "
            + "entity_name, actor_name, event_type or entity_type, optionally followed by ,asc or ,desc")
    @Schema(description = "Order of the rows: occurred_at, entity_key, entity_name (the name the row shows, ordered "
            + "ignoring case), actor_name, event_type or entity_type, optionally followed by ,asc or ,desc. "
            + "Newest first (occurred_at,desc) by default. All sorting happens in the database; "
            + "actor names ignore case with nulls last in both directions; sort_applied is always true",
            example = "entity_name,asc")
    private String sort;

    /** Number of records requested in the page. */
    @Min(value = MIN_LIMIT, message = "limit must be between 1 and 100")
    @Max(value = MAX_LIMIT, message = "limit must be between 1 and 100")
    @Schema(description = "Page size: 1 to 100, 50 by default", example = "50")
    private Integer limit;

    /** Initial offset of the page. */
    @Min(value = 0, message = "offset must be zero or positive")
    @Schema(description = "Initial offset, 0 by default", example = "0")
    private Integer offset;
}
