package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Producers whose facts the engine accepts on the shared challenge event topic, by content owner.
 *
 * <p>Tema 04 and Tema 05 move their {@code producer} to the {@code tema-XX-service-name}
 * convention of {@code contratos-kafka}; while they do, each owner may publish under more than one
 * name (expand, then contract). Names are compared exactly, never by prefix, so a new service of
 * another team cannot reach the attempt transitions by accident (#295).
 */
@SuppressWarnings("PMD.CommentSize")
public final class ChallengeEventProducers {
    /** A content team producer by the platform convention, used only to report unlisted names. */
    private static final Pattern CONTENT_TEAM_PRODUCER = Pattern.compile("^(tema|theme)-0[45]-.+");

    /** Accepted Tema 05 producers. */
    private final Set<String> practicalNames;
    /** Accepted Tema 04 producers. */
    private final Set<String> theoreticalNames;

    private ChallengeEventProducers(Set<String> practicalSet, Set<String> theoreticalSet) {
        practicalNames = practicalSet;
        theoreticalNames = theoreticalSet;
    }

    /**
     * Builds the accepted producers, ignoring blank entries and surrounding spaces.
     *
     * @param practicalNames Tema 05 producer names
     * @param theoreticalNames Tema 04 producer names
     * @return the accepted producers
     * @throws IllegalArgumentException when an owner has no name or a name belongs to both owners
     */
    public static ChallengeEventProducers of(Collection<String> practicalNames,
            Collection<String> theoreticalNames) {
        Set<String> practicalSet = names(practicalNames, "practical");
        Set<String> theoreticalSet = names(theoreticalNames, "theoretical");
        for (String name : practicalSet) {
            if (theoreticalSet.contains(name)) {
                throw new IllegalArgumentException("Producer " + name + " cannot belong to both content owners");
            }
        }
        return new ChallengeEventProducers(practicalSet, theoreticalSet);
    }

    /**
     * Content owner of a producer.
     *
     * @param producer {@code producer} of the envelope, possibly null
     * @return challenge type the producer owns, or empty when it is not accepted
     */
    public Optional<ChallengeType> typeOf(String producer) {
        if (producer == null) {
            return Optional.empty();
        }
        if (practicalNames.contains(producer)) {
            return Optional.of(ChallengeType.PRACTICAL);
        }
        if (theoreticalNames.contains(producer)) {
            return Optional.of(ChallengeType.THEORETICAL);
        }
        return Optional.empty();
    }

    /**
     * Whether a producer looks like a Tema 04 or Tema 05 service that is not accepted, the sign of
     * a rename the engine was not told about. The engine's own events are not reported.
     *
     * @param producer {@code producer} of the envelope, possibly null
     * @return true when the name follows the content team convention but is not listed
     */
    public boolean isUnlistedContentProducer(String producer) {
        return producer != null && typeOf(producer).isEmpty()
                && CONTENT_TEAM_PRODUCER.matcher(producer).matches();
    }

    /**
     * Accepted Tema 05 producers, in configuration order.
     *
     * @return unmodifiable names
     */
    public Set<String> practical() {
        return Collections.unmodifiableSet(practicalNames);
    }

    /**
     * Accepted Tema 04 producers, in configuration order.
     *
     * @return unmodifiable names
     */
    public Set<String> theoretical() {
        return Collections.unmodifiableSet(theoreticalNames);
    }

    private static Set<String> names(Collection<String> configured, String owner) {
        Set<String> names = new LinkedHashSet<>();
        if (configured != null) {
            for (String name : configured) {
                if (name != null && !name.isBlank()) {
                    names.add(name.trim());
                }
            }
        }
        if (names.isEmpty()) {
            throw new IllegalArgumentException("At least one " + owner + " producer is required");
        }
        return names;
    }
}
