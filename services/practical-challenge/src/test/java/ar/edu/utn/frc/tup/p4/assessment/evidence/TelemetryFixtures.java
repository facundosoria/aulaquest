package ar.edu.utn.frc.tup.p4.assessment.evidence;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Shared bounded telemetry fixtures. */
public final class TelemetryFixtures {
    public static final Instant START = Instant.parse("2026-10-01T10:00:00Z");
    public static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";

    private TelemetryFixtures() { }

    public static TelemetryProperties limits() {
        return new TelemetryProperties(64, 50, 2000, 1000, 1048576, 20000, 6000, 2, 8, 2, 5,
                Duration.ofMinutes(2));
    }

    public static AttemptTelemetryResponse empty() {
        Range range = new Range(START, START);
        return new AttemptTelemetryResponse("1", "1", START, START, range, range, range, 1, List.of(), List.of(),
                true, List.of(), List.of(), List.of(), List.of(), List.of());
    }
}
