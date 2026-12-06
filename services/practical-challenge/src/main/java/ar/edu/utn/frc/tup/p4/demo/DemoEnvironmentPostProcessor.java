package ar.edu.utn.frc.tup.p4.demo;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

import java.net.InetAddress;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns every external integration off when {@code app.demo.enabled=true}.
 * The overrides are registered with the highest precedence on purpose: the
 * demo is either 100% internal or it is not a demo, so an environment
 * variable that points at Kafka, Eureka or Motor must not leak into it. With
 * the flag off this class does nothing.
 *
 * <p>The demo also binds the server to the loopback interface
 * ({@code server.address=127.0.0.1}). It runs the student's code on the local
 * machine and gives every request without credentials the identity of the
 * seeded student, so it must not be reachable from the network; the local
 * front still reaches it through {@code localhost}. Sharing a demo over a
 * network requires real authentication and an isolated sandbox first: do not
 * lift the binding without both. The other protections stay: the flag is off
 * by default and the {@code prod} profile refuses to start with it on.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class DemoEnvironmentPostProcessor implements EnvironmentPostProcessor {

    /**
     * Name of the property source that holds the overrides.
     */
    private static final String SOURCE_NAME = "demoModeOverrides";

    /**
     * Profile in which the demo mode is refused.
     */
    private static final String PROD_PROFILE = "prod";

    /**
     * Value of a feature flag that is turned off.
     */
    private static final String DISABLED = "false";

    /**
     * Property that selects the Motor authoring-context adapter.
     */
    private static final String MOTOR_MODE_PROPERTY = "app.motor.verification.mode";

    /**
     * Permissive Motor adapter, the demo default.
     */
    private static final String NOOP_MOTOR_MODE = "noop";

    /**
     * HTTP Motor adapter, honored inside the demo as a dev escape hatch.
     */
    private static final String HTTP_MOTOR_MODE = "http";

    /**
     * Fake base template repository.
     */
    private static final String DEMO_BASE_TEMPLATE = "demo://git/base-template";

    /**
     * Fake commit of the demo base templates, 40 hexadecimal characters. The demo bases have no commit-addressed
     * snapshot, so the same declared fake pairs the Java base and the JavaScript base.
     */
    private static final String DEMO_BASE_TEMPLATE_SHA = "d330000000000000000000000000000000000000";

    /**
     * {@inheritDoc}
     * Does nothing unless {@code app.demo.enabled=true}.
     * @throws IllegalStateException if the demo is enabled in the {@code prod} profile
     */
    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.getProperty(DemoMode.PROPERTY, Boolean.class, false)) {
            return;
        }
        if (environment.acceptsProfiles(Profiles.of(PROD_PROFILE))) {
            throw new IllegalStateException(DemoMode.PROPERTY + " must not be enabled in the prod profile");
        }
        boolean forceMotorNoop = !isHttpMotorMode(environment);
        environment.getPropertySources().addFirst(
                new MapPropertySource(SOURCE_NAME, overrides(forceMotorNoop)));
    }

    /**
     * Tells whether an explicit HTTP Motor verification mode is configured,
     * reading the property and its environment-variable spellings, so the
     * decision never depends on how the operator spelled it.
     * @param environment the environment being processed
     * @return whether the operator chose the HTTP Motor adapter
     */
    private static boolean isHttpMotorMode(ConfigurableEnvironment environment) {
        for (String name : new String[] {MOTOR_MODE_PROPERTY, "MOTOR_VERIFICATION_MODE",
                "APP_MOTOR_VERIFICATION_MODE"}) {
            if (HTTP_MOTOR_MODE.equalsIgnoreCase(environment.getProperty(name))) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> overrides(boolean forceMotorNoop) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("server.address", InetAddress.getLoopbackAddress().getHostAddress());
        values.put("app.engine.sandbox.mode", "local");
        values.put("app.events.kafka.enabled", DISABLED);
        values.put("app.llm.kafka.enabled", DISABLED);
        values.put("app.tutor.client", "fake");
        // The demo stays fully internal by default. An explicitly configured
        // `http` Motor verification mode is the one deliberate exception: it
        // survives the overrides so the Motor hand-off can be exercised inside
        // the demo against a real Motor or a local mock (a dev escape hatch;
        // the mode and app.gateway-url are read from the environment).
        if (forceMotorNoop) {
            values.put(MOTOR_MODE_PROPERTY, NOOP_MOTOR_MODE);
        }
        values.put("app.git.default-provider", "local");
        values.put("app.git.course-source", "properties");
        values.put("app.git.github.base-template-repository", DEMO_BASE_TEMPLATE);
        values.put("app.git.github.base-template-commit-sha", DEMO_BASE_TEMPLATE_SHA);
        values.put("app.toolchain.javascript.base-template-repository", "demo://git/base-template-javascript");
        values.put("app.toolchain.javascript.base-template-commit-sha", DEMO_BASE_TEMPLATE_SHA);
        values.put("eureka.client.enabled", DISABLED);
        values.put("spring.cloud.discovery.enabled", DISABLED);
        return values;
    }
}
