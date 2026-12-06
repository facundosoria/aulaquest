package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * What the deployment decides about each toolchain, read from the
 * {@code app.toolchain.<language>.*} properties: whether the language is
 * enabled and which sandbox profile and image it runs on. A value that is not
 * configured stays the one the module declares, so a language without
 * properties behaves exactly as it did before they existed.
 *
 * <p>The language key is the lowercase name of the {@link ProgrammingLanguage},
 * for example {@code app.toolchain.typescript.enabled}.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ToolchainProperties {

    /**
     * Prefix of every toolchain property.
     */
    public static final String PREFIX = "app.toolchain";

    /**
     * Settings of every configured language, by lowercase language name.
     */
    private final Map<String, Settings> settingsByLanguage;

    /**
     * Whether a language no property mentions counts as enabled. It is only
     * {@code true} for the registry built without properties.
     */
    private final boolean everythingEnabled;

    private ToolchainProperties(Map<String, Settings> configured, boolean enableAll) {
        this.settingsByLanguage = Map.copyOf(configured);
        this.everythingEnabled = enableAll;
    }

    /**
     * Reads the toolchain properties of the environment.
     * @param environment the application environment
     * @return the settings of every language the properties mention
     */
    public static ToolchainProperties from(Environment environment) {
        Map<String, Settings> bound = Binder.get(environment)
                .bind(PREFIX, Bindable.mapOf(String.class, Settings.class))
                .orElse(Map.of());
        return new ToolchainProperties(normalized(bound), false);
    }

    /**
     * Settings with no property at all: each module keeps its own default.
     * @return the empty settings
     */
    public static ToolchainProperties none() {
        return new ToolchainProperties(Map.of(), false);
    }

    /**
     * Settings that enable every registered module, used when a registry is
     * built from a list of modules without any deployment configuration.
     * @return the settings that enable everything
     */
    public static ToolchainProperties allEnabled() {
        return new ToolchainProperties(Map.of(), true);
    }

    /**
     * Settings built from explicit values, for tests and tools.
     * @param settings the settings by lowercase language name
     * @return the properties holding them
     */
    public static ToolchainProperties of(Map<String, Settings> settings) {
        return new ToolchainProperties(normalized(settings), false);
    }

    /**
     * Whether the deployment asked for a language to be on or off.
     * @param language the language
     * @return the explicit choice, empty when the properties say nothing
     */
    public Optional<Boolean> enabled(ProgrammingLanguage language) {
        if (everythingEnabled) {
            return Optional.of(Boolean.TRUE);
        }
        return settingsOf(language).map(Settings::getEnabled);
    }

    /**
     * Sandbox runtime profile the deployment overrides, if any.
     * @param language the language
     * @return the profile id, empty when the module default applies
     */
    public Optional<String> sandboxProfileId(ProgrammingLanguage language) {
        return settingsOf(language).map(Settings::getSandboxProfileId).filter(value -> !value.isBlank());
    }

    /**
     * Development-runner image hint the deployment overrides, if any.
     * @param language the language
     * @return the image id, empty when the module default applies
     */
    public Optional<String> sandboxImageId(ProgrammingLanguage language) {
        return settingsOf(language).map(Settings::getSandboxImageId).filter(value -> !value.isBlank());
    }

    /**
     * Base template selected for a language, always as one pair. Blank counts as absent. With nothing supplied the
     * pair shipped in the source applies; a complete override replaces it as a whole; an override that sets only
     * one field of a language that ships a pair is incomplete and is never completed from the shipped pair, so a
     * repository is never combined with a commit that belongs to another one. A language without a shipped pair
     * keeps its legacy rule: a repository alone is accepted and the commit stays optional.
     * @param language language
     * @return the selection; check {@link BaseTemplate#incomplete()} before using it
     */
    public BaseTemplate baseTemplate(ProgrammingLanguage language) {
        BaseTemplate override = baseTemplateOverride(language);
        Optional<BaseTemplateDefaults.BaseTemplatePin> shipped = BaseTemplateDefaults.of(language);
        if (shipped.isEmpty()) {
            return override;
        }
        if (override.repository() == null && override.commitSha() == null) {
            return new BaseTemplate(shipped.get().repository(), shipped.get().commitSha(), false);
        }
        return new BaseTemplate(override.repository(), override.commitSha(),
                override.repository() == null || override.commitSha() == null);
    }

    /**
     * What the deployment wrote for a language, before the pair shipped in the source is applied. It tells an
     * explicit override apart from a shipped default, which {@link #baseTemplate(ProgrammingLanguage)} cannot.
     * @param language language
     * @return the override; both fields are null when the deployment says nothing
     */
    public BaseTemplate baseTemplateOverride(ProgrammingLanguage language) {
        String repository = settingsOf(language).map(Settings::getBaseTemplateRepository)
                .filter(value -> !value.isBlank()).orElse(null);
        String commitSha = settingsOf(language).map(Settings::getBaseTemplateCommitSha)
                .filter(value -> !value.isBlank()).orElse(null);
        return new BaseTemplate(repository, commitSha, false);
    }

    /**
     * Base repository selected for a language.
     * @param language language
     * @return the repository of the selected pair, empty when none is configured or the override is incomplete
     */
    public Optional<String> baseTemplateRepository(ProgrammingLanguage language) {
        BaseTemplate selected = baseTemplate(language);
        return selected.incomplete() ? Optional.empty() : Optional.ofNullable(selected.repository());
    }

    /**
     * Optional base version used for traceability.
     * @param language language
     * @return the commit of the selected pair, empty when none is configured or the override is incomplete
     */
    public Optional<String> baseTemplateCommitSha(ProgrammingLanguage language) {
        BaseTemplate selected = baseTemplate(language);
        return selected.incomplete() ? Optional.empty() : Optional.ofNullable(selected.commitSha());
    }

    /**
     * Frontend-specific base repository selected by deployment configuration.
     * @param language backend language
     * @param frontendKind selected frontend
     * @return configured repository
     */
    public Optional<String> frontendBaseTemplateRepository(ProgrammingLanguage language,
            FrontendKind frontendKind) {
        return frontendSettingsOf(language, frontendKind)
                .map(FrontendSettings::getBaseTemplateRepository).filter(value -> !value.isBlank());
    }

    /**
     * Frontend-specific pinned template commit.
     * @param language backend language
     * @param frontendKind selected frontend
     * @return configured commit
     */
    public Optional<String> frontendBaseTemplateCommitSha(ProgrammingLanguage language,
            FrontendKind frontendKind) {
        return frontendSettingsOf(language, frontendKind)
                .map(FrontendSettings::getBaseTemplateCommitSha).filter(value -> !value.isBlank());
    }

    /**
     * Tells which repository is the verified base template of a Java application that persists in an in-memory H2.
     * It is read from {@code app.toolchain.java.h2.base-template-repository}; nothing is shipped or invented, so
     * without it H2 stays unavailable.
     * @param language the backend language
     * @return the repository, empty unless it is set together with a valid commit
     */
    public Optional<String> h2BaseTemplateRepository(ProgrammingLanguage language) {
        return h2Pin(language).map(FrontendSettings::getBaseTemplateRepository);
    }

    /**
     * Gives the commit of the verified Java plus H2 base template.
     * @param language the backend language
     * @return the 40 hexadecimal characters, empty unless the pin is complete and valid
     */
    public Optional<String> h2BaseTemplateCommitSha(ProgrammingLanguage language) {
        return h2Pin(language).map(FrontendSettings::getBaseTemplateCommitSha);
    }

    /**
     * Tells whether something about the H2 pin is set but unusable: a repository without commit, a commit without
     * repository, or a commit that is not 40 hexadecimal characters.
     * @param language the backend language
     * @return true when the pin is partial or malformed
     */
    public boolean h2PinIncomplete(ProgrammingLanguage language) {
        Optional<FrontendSettings> configured = settingsOf(language).map(Settings::getH2);
        boolean anything = configured.map(pin -> isPresent(pin.getBaseTemplateRepository())
                || isPresent(pin.getBaseTemplateCommitSha())).orElse(false);
        return anything && h2Pin(language).isEmpty();
    }

    private Optional<FrontendSettings> h2Pin(ProgrammingLanguage language) {
        return settingsOf(language).map(Settings::getH2).filter(pin -> isPresent(pin.getBaseTemplateRepository())
                && pin.getBaseTemplateCommitSha() != null
                && pin.getBaseTemplateCommitSha().matches("[a-f0-9]{40}"));
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private Optional<FrontendSettings> frontendSettingsOf(ProgrammingLanguage language,
            FrontendKind frontendKind) {
        if (frontendKind == null || frontendKind == FrontendKind.NONE) {
            return Optional.empty();
        }
        return settingsOf(language).map(Settings::getFrontend)
                .map(frontends -> frontends.get(frontendKind.name().toLowerCase(Locale.ROOT)));
    }

    private Optional<Settings> settingsOf(ProgrammingLanguage language) {
        return Optional.ofNullable(settingsByLanguage.get(language.name().toLowerCase(Locale.ROOT)));
    }

    private static Map<String, Settings> normalized(Map<String, Settings> raw) {
        Map<String, Settings> normalized = new java.util.HashMap<>();
        raw.forEach((key, value) -> normalized.put(key.toLowerCase(Locale.ROOT), value));
        return normalized;
    }

    /**
     * One base template selection.
     * @param repository the repository, null when none is configured
     * @param commitSha the pinned commit, null when none is configured
     * @param incomplete true when only half of an override of a language that ships a pair was supplied
     */
    public record BaseTemplate(String repository, String commitSha, boolean incomplete) {
    }

    /**
     * The properties of one language, bound by name.
     */
    public static final class Settings {

        /**
         * Whether the language is on; null when the property is missing.
         */
        private Boolean enabled;

        /** Language base repository. */
        private String baseTemplateRepository;

        /** Language base version. */
        private String baseTemplateCommitSha;

        /**
         * Sandbox runtime profile the language is asked for.
         */
        private String sandboxProfileId;

        /**
         * Image hint of the development runner.
         */
        private String sandboxImageId;

        /** Frontend-specific template settings by lowercase frontend kind. */
        private Map<String, FrontendSettings> frontend = Map.of();

        /** Pin of the base template of a Java application that persists in an in-memory H2. */
        private FrontendSettings h2;

        /**
         * Returns the language base repository.
         * @return language base repository
         */
        public String getBaseTemplateRepository() {
            return baseTemplateRepository;
        }

        /**
         * Sets the language base repository.
         * @param value language base repository
         */
        public void setBaseTemplateRepository(String value) {
            this.baseTemplateRepository = value;
        }

        /**
         * Returns the language base version.
         * @return language base version
         */
        public String getBaseTemplateCommitSha() {
            return baseTemplateCommitSha;
        }

        /**
         * Sets the language base version.
         * @param value language base version
         */
        public void setBaseTemplateCommitSha(String value) {
            this.baseTemplateCommitSha = value;
        }

        /**
         * Whether the language is on.
         * @return the explicit value, null when missing
         */
        public Boolean getEnabled() {
            return enabled;
        }

        /**
         * Turns the language on or off.
         * @param value the explicit value
         */
        public void setEnabled(Boolean value) {
            this.enabled = value;
        }

        /**
         * Sandbox runtime profile of the language.
         * @return the override, null when missing
         */
        public String getSandboxProfileId() {
            return sandboxProfileId;
        }

        /**
         * Overrides the sandbox runtime profile.
         * @param value the profile id
         */
        public void setSandboxProfileId(String value) {
            this.sandboxProfileId = value;
        }

        /**
         * Image hint of the development runner.
         * @return the override, null when missing
         */
        public String getSandboxImageId() {
            return sandboxImageId;
        }

        /**
         * Overrides the development-runner image hint.
         * @param value the image id
         */
        public void setSandboxImageId(String value) {
            this.sandboxImageId = value;
        }

        /** @return the pin of the Java plus H2 base template, null when none is set */
        public FrontendSettings getH2() {
            return h2;
        }

        /** @param value the pin of the Java plus H2 base template */
        public void setH2(FrontendSettings value) {
            this.h2 = value;
        }

        /** @return frontend-specific template settings */
        public Map<String, FrontendSettings> getFrontend() {
            return frontend == null ? Map.of() : frontend;
        }

        /** @param value frontend-specific template settings */
        public void setFrontend(Map<String, FrontendSettings> value) {
            this.frontend = value;
        }
    }

    /** Deployment settings of one frontend template. */
    public static final class FrontendSettings {

        /** Frontend template repository. */
        private String baseTemplateRepository;

        /** Frontend template commit. */
        private String baseTemplateCommitSha;

        /** @return configured repository */
        public String getBaseTemplateRepository() {
            return baseTemplateRepository;
        }

        /** @param value configured repository */
        public void setBaseTemplateRepository(String value) {
            this.baseTemplateRepository = value;
        }

        /** @return configured commit */
        public String getBaseTemplateCommitSha() {
            return baseTemplateCommitSha;
        }

        /** @param value configured commit */
        public void setBaseTemplateCommitSha(String value) {
            this.baseTemplateCommitSha = value;
        }
    }
}
