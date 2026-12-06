package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Filters and page of the ingestion failures, as query parameters (camelCase
 * on the wire, like every query parameter). Newest failure first.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IngestionFailureQueryDto {

    /** Largest page. */
    public static final int MAX_SIZE = 100;

    /** Page size when omitted. */
    public static final int DEFAULT_SIZE = 20;

    /** Columns the list can be sorted by. */
    public static final String SORT_COLUMNS = "failedAt|sourceTeam|eventType|reasonCode|status";

    /** Team to filter by; every team when omitted. */
    @JsonProperty("source_team")
    @Schema(description = "Tema a filtrar", example = "T03")
    private String sourceTeam;

    /** Status to filter by; both when omitted. */
    @Schema(description = "FAILED o RECOVERED")
    private IngestionFailureStatus status;

    /** Stage to filter by; every stage when omitted. */
    @Schema(description = "ENVELOPE, PAYLOAD o PROCESSING")
    private IngestionFailureStage stage;

    /** Exact eventType to filter by. */
    @JsonProperty("event_type")
    @Schema(description = "eventType exacto", example = "CHALLENGE_COMPLETED")
    private String eventType;

    // Never searched in an identifier or a key (eventId, record key, the
    // technical detail): the admin searches what the list shows.
    /** Text searched in the eventType, ignoring case; enables search*. */
    @Schema(description = "Texto a buscar en el tipo de evento; habilita las listas search*")
    private String q;

    /** Teams whose visible name matched q, as the client resolved it. */
    @JsonProperty("search_source_teams")
    @Builder.Default
    @Schema(description = "Temas cuyo nombre visible coincide con q")
    private List<String> searchSourceTeams = new ArrayList<>();

    /** Event types whose visible name matched q, as the client resolved it. */
    @JsonProperty("search_event_types")
    @Builder.Default
    @Schema(description = "Tipos de evento cuyo nombre visible coincide con q")
    private List<String> searchEventTypes = new ArrayList<>();

    /** Reasons whose visible name matched q, as the client resolved it. */
    @JsonProperty("search_reasons")
    @Builder.Default
    @Schema(description = "Motivos cuyo nombre visible coincide con q")
    private List<IngestionFailureReason> searchReasons = new ArrayList<>();

    /** Start of the period, inclusive; to minus 24 hours when omitted. */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    @Schema(description = "Inicio del periodo, inclusive (ISO-8601)")
    private OffsetDateTime from;

    /** Whole history: from and the 31-day limit are ignored. */
    @Schema(description = "true para todo el historial, sin limite de 31 dias", defaultValue = "false")
    private boolean all;

    /** End of the period, exclusive; now when omitted. */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    @Schema(description = "Fin del periodo, exclusivo (ISO-8601)")
    private OffsetDateTime to;

    /** Column the list is sorted by; the failure instant when omitted. */
    @Pattern(regexp = SORT_COLUMNS)
    @Schema(description = "failedAt, sourceTeam, eventType, reasonCode o status", defaultValue = "failedAt")
    private String sort;

    /** Direction of the sort; newest or last first when omitted. */
    @Builder.Default
    @Schema(description = "ASC o DESC", defaultValue = "DESC")
    private Sort.Direction order = Sort.Direction.DESC;

    /** Zero-based page index. */
    @Min(0)
    @Builder.Default
    @Schema(defaultValue = "0")
    private Integer page = 0;

    /** Items per page. */
    @Min(1)
    @Max(MAX_SIZE)
    @Builder.Default
    @Schema(description = "Elementos por pagina (1 a 100)", defaultValue = "20")
    private Integer size = DEFAULT_SIZE;
}
