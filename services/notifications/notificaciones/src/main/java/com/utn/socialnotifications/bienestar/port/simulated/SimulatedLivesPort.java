package com.utn.socialnotifications.bienestar.port.simulated;

import com.utn.socialnotifications.bienestar.port.LivesPort;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Simulated lives port driven by configuration.
 *
 * <p>Open question with Accounting: whether they publish a balance per student and course (current
 * and ceiling lives) or only movements, and who emits the never-lost flag. Until that is answered
 * this implementation answers with the demo data of {@link BienestarSimulationProperties}, and a
 * real adapter will replace it without touching its consumers.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class SimulatedLivesPort implements LivesPort {

    /** Demo data. */
    private final BienestarSimulationProperties properties;

    /**
     * Creates the port.
     *
     * @param simulationProperties demo data.
     */
    public SimulatedLivesPort(final BienestarSimulationProperties simulationProperties) {
        this.properties = simulationProperties;
    }

    @Override
    public Optional<LivesSnapshot> livesFor(final UUID courseId, final UUID studentId) {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        return Optional.of(new LivesSnapshot(properties.getDefaultLivesCurrent(),
                properties.getDefaultLivesMax(), properties.isDefaultNeverLostLife()));
    }
}
