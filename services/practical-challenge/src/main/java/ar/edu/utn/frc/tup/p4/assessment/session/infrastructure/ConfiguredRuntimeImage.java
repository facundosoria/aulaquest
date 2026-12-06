package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.RuntimeImagePort;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * The container image a language's toolchain runs in this deployment: {@code image} of the section the session stack
 * already reads ({@code app.assessment.stack} for Java, {@code app.assessment.stack.languages.<language>} otherwise).
 * A section that declares no image, or a blank one, answers empty, so a stack whose runtime is not configured is
 * never advertised as available. It is a bean of its own so the answer does not depend on which challenge-environment
 * provider a profile registers.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ConfiguredRuntimeImage implements RuntimeImagePort {

    /** Setting that declares the image of the toolchain. */
    private static final String IMAGE_SETTING = "image";

    /** The deployment settings. */
    private final Environment environment;

    /**
     * Creates the image provider.
     * @param settings the deployment settings
     */
    public ConfiguredRuntimeImage(Environment settings) {
        this.environment = settings;
    }

    /**
     * The full name of the setting that declares the image of a language's toolchain.
     * @param language the backend language
     * @return the setting, for example {@code app.assessment.stack.languages.csharp.image}
     */
    public static String imageSetting(ProgrammingLanguage language) {
        return ConfiguredHttpServicePort.section(language) + "." + IMAGE_SETTING;
    }

    /**
     * The image the toolchain of the language runs.
     * @param language the backend language
     * @return the image; empty when its section declares none
     */
    @Override
    public Optional<String> runtimeImage(ProgrammingLanguage language) {
        if (language == null) {
            return Optional.empty();
        }
        String image = Binder.get(environment).bind(imageSetting(language), String.class).orElse(null);
        return Optional.ofNullable(image).map(String::trim).filter(value -> !value.isEmpty());
    }
}
