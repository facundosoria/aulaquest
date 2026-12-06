package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TelemetryEnvironmentConfigurationTest {
    @Test
    void telemetrySettingsHaveExplicitEnvironmentMappingsWithTypedDefaults() throws IOException {
        String yaml;
        try (InputStream source = getClass().getResourceAsStream("/application.yml")) {
            assertThat(source).isNotNull();
            yaml = new String(source.readAllBytes(), StandardCharsets.UTF_8);
        }
        Map<String, String> defaults = Map.ofEntries(
                Map.entry("MAX_SERIES", "64"), Map.entry("MAX_LANES", "50"),
                Map.entry("MAX_SPANS", "2000"), Map.entry("MAX_MARKERS", "1000"),
                Map.entry("MAX_RESPONSE_BYTES", "1048576"), Map.entry("MAX_HISTORY_BATCHES", "20000"),
                Map.entry("MAX_HISTORY_TRANSITIONS", "6000"), Map.entry("PER_ACTOR_CONCURRENCY", "2"),
                Map.entry("GLOBAL_CONCURRENCY", "8"), Map.entry("QUERY_TIMEOUT_SECONDS", "2"),
                Map.entry("ENDPOINT_TIMEOUT_SECONDS", "5"), Map.entry("CLOCK_JOIN_WINDOW", "PT2M"));
        defaults.forEach((name, value) -> assertThat(yaml)
                .contains("${ASSESSMENT_TELEMETRY_" + name + ":" + value + "}"));
    }
}
