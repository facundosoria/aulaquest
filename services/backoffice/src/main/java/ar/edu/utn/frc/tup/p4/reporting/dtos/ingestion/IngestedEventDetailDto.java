package ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/**
 * An accepted event with the failures of the same eventId and team that came
 * before it, newest first: its trace in the ingestion monitor.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IngestedEventDetailDto {

    /** The accepted event, without its payload. */
    private IngestedEventDto event;

    /** Failures of the same event, empty when it never failed (or failed before V155). */
    @Builder.Default
    private List<IngestionFailureDto> failures = List.of();
}
