package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;

import org.springframework.beans.factory.annotation.Autowired;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves the toolchain of a language from every {@link ToolchainModule} of
 * the context. It is the single lookup the engine uses, so a new language only
 * has to be registered as a module and no lookup changes.
 *
 * <p>Only the languages that are enabled are exposed: a module can be
 * registered and switched off by {@code app.toolchain.<language>.enabled}, and
 * then the registry answers as if nobody served that language. The Java module
 * is mandatory and cannot be switched off.
 *
 * <p>Every language of a module resolves to the same instance, so a runtime
 * that serves several languages shares one binding.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ToolchainRegistry {

    /**
     * Toolchain of each enabled language.
     */
    private final Map<ProgrammingLanguage, Toolchain> toolchainsByLanguage;

    /** Layouts remain readable after a deployment disables new execution. */
    private final Map<ProgrammingLanguage, ProjectLayout> declaredLayouts;

    /**
     * Builds the registry from every registered module with all of them
     * enabled and no property override. It is the constructor Spring uses when
     * the class is registered on its own, as the context tests do; the
     * application builds the registry with the deployment properties.
     * @param modules the toolchain modules of the context, at least one
     * @throws IllegalArgumentException if none is registered, one serves no
     *         language, or two of them claim the same language
     */
    @Autowired
    public ToolchainRegistry(List<ToolchainModule> modules) {
        this(modules, ToolchainProperties.allEnabled());
    }

    /**
     * Builds the registry from every registered module and the deployment
     * properties.
     * @param modules the toolchain modules of the context, at least one
     * @param properties what the deployment decides about each language
     * @throws IllegalArgumentException if none is registered, one serves no
     *         language, or two of them claim the same language
     * @throws IllegalStateException if a mandatory module is switched off
     */
    public ToolchainRegistry(List<ToolchainModule> modules, ToolchainProperties properties) {
        if (modules == null || modules.isEmpty()) {
            throw new IllegalArgumentException("At least one toolchain module must be registered");
        }
        Map<ProgrammingLanguage, Toolchain> toolchains = new EnumMap<>(ProgrammingLanguage.class);
        Set<ProgrammingLanguage> claimed = EnumSet.noneOf(ProgrammingLanguage.class);
        for (ToolchainModule module : modules) {
            register(module, properties, toolchains, claimed);
        }
        this.toolchainsByLanguage = Collections.unmodifiableMap(toolchains);
        Map<ProgrammingLanguage, ProjectLayout> layouts = new EnumMap<>(ProgrammingLanguage.class);
        modules.forEach(module -> module.languages().forEach(language -> layouts.put(language, module.projectLayout())));
        this.declaredLayouts = Collections.unmodifiableMap(layouts);
    }

    /**
     * Finds the toolchain that serves a language.
     * @param language the language of the solution
     * @return the toolchain, or empty when no enabled module serves it
     */
    public Optional<Toolchain> find(ProgrammingLanguage language) {
        return Optional.ofNullable(toolchainsByLanguage.get(language));
    }

    /**
     * Whether an enabled module serves a language.
     * @param language the language
     * @return {@code true} when it is enabled
     */
    public boolean isEnabled(ProgrammingLanguage language) {
        return toolchainsByLanguage.containsKey(language);
    }

    /**
     * The languages that are enabled, in the order of the enum.
     * @return the enabled languages
     */
    public List<ProgrammingLanguage> enabledLanguages() {
        return List.copyOf(toolchainsByLanguage.keySet());
    }

    /**
     * Requires a language to be enabled.
     * @param language the language the request named, may be null
     * @throws UnsupportedLanguageException if no enabled module serves it
     */
    public void require(ProgrammingLanguage language) {
        if (language == null || !isEnabled(language)) {
            throw new UnsupportedLanguageException(language == null ? "null" : language.name(),
                    enabledLanguages().stream().map(ProgrammingLanguage::name).toList());
        }
    }

    /**
     * Slots an authored project of a language must fill.
     * @param language the language of the project
     * @return the layout declared by its toolchain
     * @throws IllegalStateException if no registered module declares it
     */
    public ProjectLayout layoutOf(ProgrammingLanguage language) {
        return Optional.ofNullable(declaredLayouts.get(language))
                .orElseThrow(() -> new IllegalStateException("No toolchain serves the language: " + language));
    }

    private static void register(ToolchainModule module, ToolchainProperties properties,
            Map<ProgrammingLanguage, Toolchain> toolchains, Set<ProgrammingLanguage> claimed) {
        if (module.languages() == null || module.languages().isEmpty()) {
            throw new IllegalArgumentException(
                    "A toolchain module must serve at least one language: " + module.getClass().getName());
        }
        for (ProgrammingLanguage language : module.languages()) {
            if (!claimed.add(language)) {
                throw new IllegalArgumentException("Two toolchain modules claim the same language: " + language);
            }
        }
        for (ProgrammingLanguage language : module.languages()) {
            if (isEnabled(module, properties, language)) {
                toolchains.put(language, toolchainOf(module, properties, language));
            }
        }
    }

    private static boolean isEnabled(ToolchainModule module, ToolchainProperties properties,
            ProgrammingLanguage language) {
        Optional<Boolean> requested = properties.enabled(language);
        if (module.mandatory(language)) {
            if (requested.isPresent() && !requested.get()) {
                throw new IllegalStateException("The " + language + " toolchain is mandatory and cannot be disabled: "
                        + ToolchainProperties.PREFIX + "." + language.name().toLowerCase(Locale.ROOT)
                        + ".enabled must not be false");
            }
            return true;
        }
        return requested.orElseGet(() -> module.enabledByDefault(language));
    }

    private static void requireActivationMetadata(ToolchainModule module, ToolchainProperties properties,
            ProgrammingLanguage language) {
        String key = ToolchainProperties.PREFIX + "." + language.name().toLowerCase(Locale.ROOT);
        Set<ActivationRequirement> required = module.activationRequirements(language);
        if (required.contains(ActivationRequirement.CONFIRMED_SANDBOX_PROFILE) && properties.sandboxProfileId(language)
                .filter(profile -> !profile.endsWith("-proposed")).isEmpty()) {
            throw new IllegalStateException("Enabled " + language + " requires " + key + ".sandbox-profile-id"
                    + " agreed with Sandbox; the proposed profile is not executable configuration");
        }
        if (required.contains(ActivationRequirement.PINNED_BASE_TEMPLATE)
                && (properties.baseTemplateRepository(language).isEmpty() || properties.baseTemplateCommitSha(language)
                        .filter(sha -> sha.matches("[a-f0-9]{40}")).isEmpty())) {
            throw new IllegalStateException("Enabled " + language + " requires a published base-template-repository"
                    + " and a pinned 40-character base-template-commit-sha");
        }
    }

    private static Toolchain toolchainOf(ToolchainModule module, ToolchainProperties properties,
            ProgrammingLanguage language) {
        // C# activation metadata is judged when a C# challenge is created (ChallengeLanguagePolicy), not at startup:
        // the language stays selectable and a missing mode, profile or template is reported on use.
        if (language != ProgrammingLanguage.CSHARP) {
            requireActivationMetadata(module, properties, language);
        }
        ToolchainDescriptor declared = module.descriptor();
        ToolchainDescriptor effective = new ToolchainDescriptor(declared.extensions(),
                declared.defaultSolutionFile(),
                properties.sandboxProfileId(language).orElse(declared.sandboxProfileId()),
                properties.sandboxImageId(language).orElse(declared.sandboxImageId()));
        return new Toolchain(effective, module.projectLayout());
    }
}
