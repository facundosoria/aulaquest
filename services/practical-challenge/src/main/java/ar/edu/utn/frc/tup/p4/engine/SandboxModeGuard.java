package ar.edu.utn.frc.tup.p4.engine;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/**
 * Startup guard of the sandbox mode: in the {@code prod} profile the only
 * valid mode is {@code kafka}, because the local mode runs the student's code
 * in the service's own JVM, without any isolation. It fails the startup
 * instead of letting the service run in a mode that must not reach production.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SandboxModeGuard {

    /**
     * Name of the production profile.
     */
    private static final String PROD_PROFILE = "prod";

    /**
     * Value of the mode property that means asynchronous.
     */
    private static final String KAFKA_MODE = "kafka";

    /**
     * Checks that the mode is allowed in the active profiles.
     * @param environment the environment, to know the active profiles
     * @param mode the value of {@code app.engine.sandbox.mode}
     * @throws IllegalStateException if the profile is {@code prod} and the mode is not {@code kafka}
     */
    public SandboxModeGuard(Environment environment, String mode) {
        if (environment.acceptsProfiles(Profiles.of(PROD_PROFILE))
                && environment.getProperty("app.engine.local-node-runner.enabled", Boolean.class, false)) {
            throw new IllegalStateException("Local Node runner cannot be enabled in the prod profile");
        }
        if (environment.acceptsProfiles(Profiles.of(PROD_PROFILE)) && !KAFKA_MODE.equals(mode)) {
            throw new IllegalStateException("app.engine.sandbox.mode must be '" + KAFKA_MODE
                    + "' in the prod profile, but it is '" + mode + "': the local mode executes code without isolation");
        }
    }
}
