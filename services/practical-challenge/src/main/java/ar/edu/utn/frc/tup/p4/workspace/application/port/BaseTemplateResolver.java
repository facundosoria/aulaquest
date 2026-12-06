package ar.edu.utn.frc.tup.p4.workspace.application.port;

import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;

import ar.edu.utn.frc.tup.p4.engine.toolchain.BaseTemplateDefaults;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;

import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Resolves the base template a repository is generated from, applying a single
 * precedence rule: the preferred template wins, then a frontend-specific or
 * language template, then the Java-only global template, and finally the pair
 * the service ships in the source when the deployment configures nothing. A
 * selected frontend must have its own template. The preferred template is the one stored on the challenge type
 * when the template repository of a challenge is created, and the one stored
 * on the challenge row itself when the student repository of an attempt is
 * generated.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class BaseTemplateResolver {

    /** Deployment settings for language templates, read on every resolution. */
    private final Supplier<ToolchainProperties> settingsSource;

    /** Creates a resolver without deployment overrides. */
    public BaseTemplateResolver() {
        this(new StandardEnvironment());
    }

    /**
     * Creates the configured resolver.
     * @param settings deployment environment
     */
    @Autowired
    public BaseTemplateResolver(Environment settings) {
        this.settingsSource = () -> ToolchainProperties.from(settings);
    }

    /**
     * Creates a resolver over fixed settings, so a catalog can ask the question creation asks.
     * @param settings the language template settings
     */
    public BaseTemplateResolver(ToolchainProperties settings) {
        this.settingsSource = () -> settings;
    }

    /**
     * Resolves row, language property, the Java-only global fallback and finally the pair shipped in the source.
     * @param repository preferred repository
     * @param sha preferred version
     * @param global global Java repository
     * @param globalSha global Java version
     * @param language challenge language
     * @return selected template
     */
    public ResolvedBaseTemplate resolve(String repository, String sha, String global, String globalSha,
            ProgrammingLanguage language) {
        return resolve(repository, sha, global, globalSha, language, FrontendKind.NONE);
    }

    /**
     * Resolves a base template with an optional frontend-specific deployment override.
     * @param repository preferred repository
     * @param sha preferred commit
     * @param global global Java repository
     * @param globalSha global Java commit
     * @param language backend language
     * @param frontendKind selected frontend
     * @return resolved template
     */
    public ResolvedBaseTemplate resolve(String repository, String sha, String global, String globalSha,
            ProgrammingLanguage language, FrontendKind frontendKind) {
        if (isPresent(repository)) {
            return new ResolvedBaseTemplate(repository, sha);
        }
        String prefix = "app.toolchain." + language.name().toLowerCase(Locale.ROOT);
        ToolchainProperties settings = settingsSource.get();
        String frontendConfigured = settings.frontendBaseTemplateRepository(language, frontendKind).orElse(null);
        if (isPresent(frontendConfigured)) {
            return new ResolvedBaseTemplate(frontendConfigured,
                    settings.frontendBaseTemplateCommitSha(language, frontendKind).orElse(null));
        }
        if (frontendKind != null && frontendKind != FrontendKind.NONE) {
            throw new WorkspaceNotConfiguredException(prefix + ".frontend."
                    + frontendKind.name().toLowerCase(Locale.ROOT)
                    + ".base-template-repository is not configured");
        }
        if (language == ProgrammingLanguage.JAVA) {
            return resolveJava(settings, global, globalSha);
        }
        if (settings.baseTemplate(language).incomplete()) {
            throw new WorkspaceNotConfiguredException(prefix + ".base-template-repository and "
                    + prefix + ".base-template-commit-sha must be set together; the base template pin is incomplete");
        }
        String configured = settings.baseTemplateRepository(language).orElse(null);
        if (isPresent(configured)) {
            return new ResolvedBaseTemplate(configured, settings.baseTemplateCommitSha(language).orElse(null));
        }
        throw new WorkspaceNotConfiguredException(prefix + ".base-template-repository is not configured");
    }

    /**
     * Resolves a Java backend template. Java keeps its legacy rule, where a deployment repository alone is accepted
     * and the commit stays optional, and gains the verified pair the service ships for a deployment that configures
     * nothing. The shipped commit completes only the repository it belongs to, matching the reference as a
     * {@link RepositorySlug} so a URL, a {@code .git} suffix or a different case still names it: a custom repository,
     * a branch name or a short SHA is never completed with a commit of the canonical template. A commit without a
     * repository is refused instead of silently falling back to the shipped pair.
     * @param settings deployment settings
     * @param global global Java repository of the Git configuration
     * @param globalSha global Java commit of the Git configuration
     * @return the selected template
     */
    private static ResolvedBaseTemplate resolveJava(ToolchainProperties settings, String global, String globalSha) {
        ToolchainProperties.BaseTemplate override = settings.baseTemplateOverride(ProgrammingLanguage.JAVA);
        Optional<BaseTemplateDefaults.BaseTemplatePin> shipped = BaseTemplateDefaults.of(ProgrammingLanguage.JAVA);
        if (isPresent(override.repository())) {
            return new ResolvedBaseTemplate(override.repository(),
                    completedCommitSha(override.repository(), override.commitSha(), shipped));
        }
        if (isPresent(override.commitSha())) {
            throw new WorkspaceNotConfiguredException("app.toolchain.java.base-template-repository must be set "
                    + "together with app.toolchain.java.base-template-commit-sha; a commit alone selects no template");
        }
        if (!isPresent(global)) {
            return shipped.map(pin -> new ResolvedBaseTemplate(pin.repository(), pin.commitSha()))
                    .orElseThrow(() -> new WorkspaceNotConfiguredException(
                            "No base template is configured for the challenge type or globally"));
        }
        if (isPresent(globalSha)) {
            return new ResolvedBaseTemplate(global, globalSha);
        }
        return new ResolvedBaseTemplate(global, completedCommitSha(global, null, shipped));
    }

    /**
     * Completes an absent commit with the shipped one only when the reference names the repository that pin belongs
     * to. The comparison goes through {@link RepositorySlug}, so the forms the module already accepts (an absolute
     * URL, a scp-like reference, a plain {@code owner/name}, a {@code .git} suffix, any case) all match, and a
     * reference that cannot be parsed never does.
     * @param repository repository the deployment configured
     * @param commitSha commit the deployment configured, null or blank when it wrote none
     * @param shipped the pair shipped for the language, empty when there is none
     * @return the configured commit, the shipped commit of that same repository, or null
     */
    private static String completedCommitSha(String repository, String commitSha,
            Optional<BaseTemplateDefaults.BaseTemplatePin> shipped) {
        if (isPresent(commitSha)) {
            return commitSha;
        }
        return shipped.filter(pin -> namesTheSameRepository(pin.repository(), repository))
                .map(BaseTemplateDefaults.BaseTemplatePin::commitSha)
                .orElse(null);
    }

    /**
     * Tells whether two repository references address the same repository.
     * @param left one reference
     * @param right the other reference
     * @return true when both resolve to the same owner and name, ignoring case
     */
    private static boolean namesTheSameRepository(String left, String right) {
        try {
            RepositorySlug first = RepositorySlug.of(left);
            RepositorySlug second = RepositorySlug.of(right);
            return first.name().equalsIgnoreCase(second.name())
                    && first.owner().equalsIgnoreCase(second.owner());
        } catch (ProviderClientException unparseable) {
            return false;
        }
    }

    /**
     * Resolves the template of a challenge that may persist in an in-memory H2. For H2 the verified Java plus H2
     * template named by the deployment wins over the one of the challenge type, because the type row says nothing about
     * the database; without a pin, or with a frontend (which needs a pin of its own that does not exist yet), it fails
     * instead of generating a repository that has no H2. Anything else resolves as before.
     * @param repository preferred repository
     * @param sha preferred commit
     * @param global global Java repository
     * @param globalSha global Java commit
     * @param language backend language
     * @param frontendKind selected frontend
     * @param persistenceKind the persistence of the challenge, null for none
     * @return resolved template
     */
    public ResolvedBaseTemplate resolveForPersistence(String repository, String sha, String global, String globalSha,
            ProgrammingLanguage language, FrontendKind frontendKind, PersistenceKind persistenceKind) {
        if (persistenceKind != PersistenceKind.H2) {
            return frontendKind == null || frontendKind == FrontendKind.NONE
                    ? resolve(repository, sha, global, globalSha, language, frontendKind)
                    : resolveSelectedFrontend(repository, sha, global, globalSha, language, frontendKind);
        }
        String prefix = "app.toolchain." + language.name().toLowerCase(Locale.ROOT) + ".h2";
        if (frontendKind != null && frontendKind != FrontendKind.NONE) {
            throw new WorkspaceNotConfiguredException("A Java plus H2 base template with a "
                    + frontendKind.name().toLowerCase(Locale.ROOT) + " frontend is not configured");
        }
        ToolchainProperties settings = settingsSource.get();
        if (settings.h2PinIncomplete(language)) {
            throw new WorkspaceNotConfiguredException(prefix + ".base-template-repository and " + prefix
                    + ".base-template-commit-sha must be set together to a 40-character commit; the pin is incomplete");
        }
        String configured = settings.h2BaseTemplateRepository(language).orElse(null);
        if (!isPresent(configured)) {
            throw new WorkspaceNotConfiguredException(prefix + ".base-template-repository is not configured");
        }
        return new ResolvedBaseTemplate(configured, settings.h2BaseTemplateCommitSha(language).orElse(null));
    }

    /**
     * Resolves the deployment template for a selected Java frontend.
     *
     * <p>A challenge-type row may carry a legacy Java-only repository. It must
     * not override the frontend-specific repository selected by the teacher.
     * Callers that are creating or snapshotting a Java challenge therefore use
     * this entry point instead of treating the persisted generic repository as
     * preferred.</p>
     *
     * @param global global Java repository
     * @param globalSha global Java version
     * @param language backend language
     * @param frontendKind selected frontend
     * @return the selected frontend template
     */
    public ResolvedBaseTemplate resolveSelectedFrontend(String global, String globalSha,
            ProgrammingLanguage language, FrontendKind frontendKind) {
        return resolve(null, null, global, globalSha, language, frontendKind);
    }

    /**
     * Resolves a selected frontend, retaining an already bound frontend template
     * when no deployment override is available.
     *
     * @param repository previously bound template repository
     * @param sha previously bound template commit
     * @param global global Java repository
     * @param globalSha global Java version
     * @param language backend language
     * @param frontendKind selected frontend
     * @return the selected frontend template
     */
    public ResolvedBaseTemplate resolveSelectedFrontend(String repository, String sha, String global,
            String globalSha, ProgrammingLanguage language, FrontendKind frontendKind) {
        try {
            return resolveSelectedFrontend(global, globalSha, language, frontendKind);
        } catch (WorkspaceNotConfiguredException noConfiguredFrontend) {
            if (isPresent(repository)) {
                return new ResolvedBaseTemplate(repository, sha);
            }
            throw noConfiguredFrontend;
        }
    }


    /**
     * Resolves the base template to use. When the fallback is the global base
     * template, its configured pinned commit is carried along as the
     * traceability of that global base version.
     * @param preferredTemplateRepository the preferred template repository, may be null
     * @param preferredTemplateCommitSha the preferred template version sha, may be null
     * @param globalBaseTemplate the global base template, may be null
     * @param globalBaseTemplateCommitSha the pinned commit of the global base template, may be null
     * @return the resolved base template
     */
    public ResolvedBaseTemplate resolve(String preferredTemplateRepository, String preferredTemplateCommitSha,
            String globalBaseTemplate, String globalBaseTemplateCommitSha) {
        if (isPresent(preferredTemplateRepository)) {
            return new ResolvedBaseTemplate(preferredTemplateRepository, preferredTemplateCommitSha);
        }
        if (isPresent(globalBaseTemplate)) {
            return new ResolvedBaseTemplate(globalBaseTemplate, globalBaseTemplateCommitSha);
        }
        throw new WorkspaceNotConfiguredException(
                "No base template is configured for the challenge type or globally");
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }
}
