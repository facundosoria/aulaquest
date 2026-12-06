package com.utn.socialnotifications.bienestar.port.simulated;

import com.utn.socialnotifications.bienestar.port.CurriculumPort;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Simulated curriculum port driven by configuration.
 *
 * <p>Open question with the courses and roadmap groups: who publishes the challenge placement and
 * the available mandatory counts, under which event name and how often. Until that is answered this
 * implementation answers with the demo data of {@link BienestarSimulationProperties}, and a real
 * adapter will replace it without touching its consumers.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class SimulatedCurriculumPort implements CurriculumPort {

    /** Demo data. */
    private final BienestarSimulationProperties properties;

    /**
     * Creates the port.
     *
     * @param simulationProperties demo data.
     */
    public SimulatedCurriculumPort(final BienestarSimulationProperties simulationProperties) {
        this.properties = simulationProperties;
    }

    @Override
    public Optional<ChallengePlacement> locate(final String challengeId) {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        final BienestarSimulationProperties.ChallengeRule rule = properties.getChallenges().get(challengeId);
        if (rule != null && rule.getCourseId() != null) {
            return Optional.of(new ChallengePlacement(rule.getCourseId(), rule.isMandatory()));
        }
        if (properties.getFallbackCourseId() != null) {
            return Optional.of(new ChallengePlacement(properties.getFallbackCourseId(), true));
        }
        return Optional.empty();
    }

    @Override
    public Optional<ProgressAvailability> availableFor(final UUID courseId, final UUID studentId) {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        return Optional.of(new ProgressAvailability(properties.getDefaultMandatoryCompleted(),
                properties.getDefaultMandatoryAvailable(), properties.getDefaultOptionalAvailable()));
    }
}
