package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.Map;
import java.util.Optional;

/**
 * Source-controlled, versioned base-template pins that ship with the service. A pin is functional metadata that
 * the developers verified and published, so it lives here instead of in a per-language environment variable.
 * A deployment may still override it with {@code app.toolchain.<language>.base-template-*}; that setting is the
 * compatibility adapter for configurations written before the pin moved into the source.
 *
 * <p>A language without an entry has no default: it stays unconfigured until the deployment sets a repository,
 * and never falls back to another language's template. Add an entry only for a template that is already
 * published and pinned to a real commit.
 */
@SuppressWarnings("PMD.CommentSize")
public final class BaseTemplateDefaults {

    /** Version of this inventory; raise it when an entry is added, removed or repinned. */
    public static final int VERSION = 3;

    /** Base template of the JavaScript language, as shipped before the pin moved into the source. */
    private static final BaseTemplatePin JAVASCRIPT = new BaseTemplatePin(
            "Plataforma-Unificada-TPI/base-template-javascript", "45641f57b0cc09e89aa35337f0ec112b6de61c37");

    /** Base template of the Java language, the one the platform verifies and publishes for its challenges. */
    private static final BaseTemplatePin JAVA = new BaseTemplatePin(
            "Plataforma-Unificada-TPI/base-template", "86517c153624b40b74d6f91773aeaa607a5d26ea");

    /** Pins by language. C# and TypeScript have no published pin yet. */
    private static final Map<ProgrammingLanguage, BaseTemplatePin> PINS = Map.of(
            ProgrammingLanguage.JAVASCRIPT, JAVASCRIPT,
            ProgrammingLanguage.JAVA, JAVA);

    private BaseTemplateDefaults() {
    }

    /**
     * Finds the shipped pin of a language.
     * @param language the language
     * @return the pin, empty when the language ships none
     */
    public static Optional<BaseTemplatePin> of(ProgrammingLanguage language) {
        return Optional.ofNullable(PINS.get(language));
    }

    /**
     * A published template repository pinned to one commit.
     * @param repository the {@code owner/name} slug of the repository
     * @param commitSha the full 40-character commit the template is pinned to
     */
    public record BaseTemplatePin(String repository, String commitSha) {

        /**
         * Validates the pin where it is declared.
         * @throws IllegalArgumentException if the repository is blank or the commit is not a full SHA
         */
        public BaseTemplatePin {
            if (repository == null || repository.isBlank()) {
                throw new IllegalArgumentException("A base template pin needs a repository");
            }
            if (commitSha == null || !commitSha.matches("[a-f0-9]{40}")) {
                throw new IllegalArgumentException("A base template pin needs a full 40-character commit SHA");
            }
        }
    }
}
