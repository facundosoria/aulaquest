package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeStackResolver;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

/**
 * Resolves challenge-specific stacks from the T02 catalog configuration.
 * The legacy {@code app.assessment.stack.*} settings remain the fallback.
 */
@Component
@ConfigurationProperties(prefix = "app.assessment")
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class ConfiguredChallengeStackResolver implements ChallengeStackResolver {

    /** Challenge-specific stacks keyed by challenge identifier. */
    private Map<String, StackProperties> challengeStacks = Map.of();

    /**
     * Sets challenge-specific stack values bound by Spring Boot.
     * @param values values keyed by challenge identifier
     */
    public void setChallengeStacks(Map<String, StackProperties> values) {
        this.challengeStacks = values == null ? Map.of() : Map.copyOf(values);
    }

    /**
     * Resolves the stack configured for a challenge.
     * @param challengeId challenge identifier
     * @return the challenge stack, or empty when none is configured
     */
    @Override
    public Optional<StackProperties> resolve(String challengeId) {
        if (challengeId == null || challengeId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(challengeStacks.get(challengeId));
    }
}
