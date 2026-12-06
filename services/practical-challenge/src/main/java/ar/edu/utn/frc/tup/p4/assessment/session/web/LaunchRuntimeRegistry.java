package ar.edu.utn.frc.tup.p4.assessment.session.web;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Picks the launch strategy for the runtime a caller names. A missing or unknown value falls back to
 * the container runtime, so a client that never heard of {@code runtime} keeps the original answer.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class LaunchRuntimeRegistry {

    /** Profiles by identifier. */
    private final Map<String, LaunchRuntimeProfile> profiles;

    /** Profile used when the caller names none. */
    private final LaunchRuntimeProfile fallback;

    /**
     * Creates the registry.
     * @param available every profile the application defines
     */
    public LaunchRuntimeRegistry(List<LaunchRuntimeProfile> available) {
        this.profiles = available.stream()
                .collect(Collectors.toUnmodifiableMap(LaunchRuntimeProfile::id, Function.identity()));
        this.fallback = profiles.get(ContainerLaunchRuntimeProfile.RUNTIME_ID);
        if (fallback == null) {
            throw new IllegalStateException("the container launch runtime is required as the default");
        }
    }

    /**
     * Resolves a runtime identifier.
     * @param runtime the identifier the caller sent, possibly null
     * @return its profile, or the container profile when it is missing or unknown
     */
    public LaunchRuntimeProfile resolve(String runtime) {
        if (runtime == null) {
            return fallback;
        }
        return profiles.getOrDefault(runtime.trim().toLowerCase(Locale.ROOT), fallback);
    }
}
