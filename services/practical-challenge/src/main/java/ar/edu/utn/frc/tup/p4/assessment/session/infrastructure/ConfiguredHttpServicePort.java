package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.HttpServiceStackPort;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The container port a language's toolchain declares for an HTTP service in this deployment: {@code http-port} of
 * the section the session stack already reads ({@code app.assessment.stack} for Java, {@code
 * app.assessment.stack.languages.<language>} otherwise). A language is an HTTP service only when its section also
 * serves {@code RUN}; a section that declares no port, a malformed one or one outside the TCP range answers empty,
 * so a technology whose toolchain cannot serve an HTTP service here is never advertised as one. It is a bean of its
 * own so the answer does not depend on which challenge-environment provider a profile registers.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ConfiguredHttpServicePort implements HttpServiceStackPort {

    /** Prefix of the stack sections of the deployment. */
    static final String PREFIX = "app.assessment.stack";

    /** Kinds of run a section serves when it declares none, the same default as {@link StackProperties}. */
    private static final List<String> DEFAULT_KINDS = List.of("BUILD", "RUN", "TEST");

    /** Kind a toolchain must serve to start an HTTP service. */
    private static final String RUN = "RUN";

    /** Setting that declares the container port of an HTTP service. */
    private static final String HTTP_PORT_SETTING = "http-port";

    /** Highest TCP port. */
    private static final int MAX_PORT = 65_535;

    /** The deployment settings. */
    private final Environment environment;

    /**
     * Creates the port provider.
     * @param settings the deployment settings
     */
    public ConfiguredHttpServicePort(Environment settings) {
        this.environment = settings;
    }

    /**
     * The container port an HTTP service of the language listens on.
     * @param language the backend language
     * @return the port; empty when its section serves no {@code RUN} or declares no usable port
     */
    @Override
    public OptionalInt httpServicePort(ProgrammingLanguage language) {
        if (language == null) {
            return OptionalInt.empty();
        }
        String section = section(language);
        return kinds(section).contains(RUN) ? httpPort(section) : OptionalInt.empty();
    }

    static String section(ProgrammingLanguage language) {
        return language == ProgrammingLanguage.JAVA ? PREFIX
                : PREFIX + ".languages." + language.name().toLowerCase(Locale.ROOT);
    }

    private List<String> kinds(String section) {
        try {
            return Binder.get(environment).bind(section + ".kinds", Bindable.listOf(String.class))
                    .orElse(DEFAULT_KINDS).stream().map(String::trim).toList();
        } catch (BindException | IllegalArgumentException malformed) {
            return List.of();
        }
    }

    private OptionalInt httpPort(String section) {
        Optional<Integer> port;
        try {
            port = Binder.get(environment).bind(section + "." + HTTP_PORT_SETTING, Integer.class)
                    .map(Optional::of).orElse(Optional.empty());
        } catch (BindException | IllegalArgumentException malformed) {
            return OptionalInt.empty();
        }
        if (port.isEmpty() || port.get() < 1 || port.get() > MAX_PORT) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(port.get());
    }
}
