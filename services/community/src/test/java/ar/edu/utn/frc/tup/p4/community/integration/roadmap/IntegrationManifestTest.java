package ar.edu.utn.frc.tup.p4.community.integration.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Locks the onboarding scope that {@link RoadmapClient} needs to request its service token. */
class IntegrationManifestTest {

    /** Integration manifest consumed by the platform onboarding. */
    private static final Path INTEGRATION = Path.of("tpi-integration.yml");

    @Test
    @DisplayName("The integration manifest declares the Roadmap window scope")
    void declaresTheRoadmapWindowScope() throws IOException {
        assertThat(needs()).contains(RoadmapClient.WINDOW_SCOPE);
    }

    private List<String> needs() throws IOException {
        final String line = Files.readAllLines(INTEGRATION).stream()
                .filter(candidate -> candidate.trim().startsWith("needs:"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("tpi-integration.yml has no needs list"));
        final int start = line.indexOf('[');
        final int end = line.indexOf(']');
        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        return Arrays.stream(line.substring(start + 1, end).split(","))
                .map(String::trim)
                .filter(scope -> !scope.isEmpty())
                .toList();
    }
}
