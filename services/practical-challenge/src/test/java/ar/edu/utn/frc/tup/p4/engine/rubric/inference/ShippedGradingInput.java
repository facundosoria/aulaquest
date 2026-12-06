package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/** Binds the grading input rules exactly as {@code application.yml} ships them, so tests cover the real policy. */
public final class ShippedGradingInput {

    private ShippedGradingInput() {
    }

    /**
     * Shipped configuration.
     * @return the bound properties
     */
    public static GradingInputProperties properties() {
        try {
            List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                    .load("application.yml", new ClassPathResource("application.yml"));
            return new Binder(ConfigurationPropertySources.from(sources),
                    new PropertySourcesPlaceholdersResolver(sources))
                    .bind("app.engine.grading.input", GradingInputProperties.class).get();
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /**
     * Policy built from the shipped configuration.
     * @return the policy
     */
    public static GradingInferenceSourcePolicy policy() {
        return new GradingInferenceSourcePolicy(properties());
    }
}
