package com.utn.socialnotifications.bienestar.port.simulated;

import com.utn.socialnotifications.bienestar.port.RankingPort;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Simulated ranking port driven by configuration.
 *
 * <p>Open question with the ranking owner (to be identified with the challenges group): who emits
 * the two-week experience, the percentile and the course median, under which event name and how
 * often. Until that is answered this implementation answers with the demo data of
 * {@link BienestarSimulationProperties}, and a real adapter will replace it without touching its
 * consumers.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class SimulatedRankingPort implements RankingPort {

    /** Demo data. */
    private final BienestarSimulationProperties properties;

    /**
     * Creates the port.
     *
     * @param simulationProperties demo data.
     */
    public SimulatedRankingPort(final BienestarSimulationProperties simulationProperties) {
        this.properties = simulationProperties;
    }

    @Override
    public Optional<RankingSnapshot> snapshotFor(final UUID courseId, final UUID studentId) {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        return Optional.of(new RankingSnapshot(properties.getDefaultXpRecent(),
                properties.getDefaultPercentile(), properties.getDefaultXpMedianCourse()));
    }
}
