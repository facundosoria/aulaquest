package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.OffsetDateTime;

/**
 * Period of the ingestion monitor overview, as query parameters. Without
 * them the period is the last 24 hours; it can span up to 31 days, or the
 * whole history with all=true.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IngestionPeriodQueryDto {

    /** Start of the period, inclusive; to minus 24 hours when omitted. */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    @Schema(description = "Inicio del periodo, inclusive (ISO-8601)", example = "2026-10-27T00:00:00Z")
    private OffsetDateTime from;

    /** End of the period, exclusive; now when omitted. */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    @Schema(description = "Fin del periodo, exclusivo (ISO-8601)", example = "2026-10-28T00:00:00Z")
    private OffsetDateTime to;

    /** Whole history: from and the 31-day limit are ignored. */
    @Schema(description = "true para todo el historial, sin limite de 31 dias", defaultValue = "false")
    private boolean all;
}
