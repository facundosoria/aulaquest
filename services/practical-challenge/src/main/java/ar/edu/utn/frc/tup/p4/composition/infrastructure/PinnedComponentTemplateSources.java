package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Resolves component templates from the pins the platform already verified for challenge creation: the base
 * template of a language and the frontend of a language composite, both through {@link BaseTemplateResolver}. It
 * adds no catalog of its own. A pin counts only as a repository with a full 40-character SHA; a blank SHA would
 * mean "whatever the branch is today" and is refused.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class PinnedComponentTemplateSources implements ComponentTemplateSources {

    /** Code of a source that is not configured. */
    private static final String NOT_CONFIGURED = "TEMPLATE_SOURCE_UNAVAILABLE";

    /** Code of a source that is not pinned to a full commit. */
    private static final String NOT_PINNED = "TEMPLATE_PIN_MISSING";

    /** Code of a technology that has no template for the function. */
    private static final String UNSUPPORTED = "FUNCTION_UNSUPPORTED";

    /** A full Git commit id. */
    private static final Pattern FULL_SHA = Pattern.compile("[a-f0-9]{40}");

    /** Folder a Java composite template keeps its frontend in. */
    private static final String FRONTEND_FOLDER = "frontend/";

    /** Backend languages whose toolchain has a frontend pin section ({@code app.toolchain.<language>.frontend}). */
    private static final Set<ProgrammingLanguage> FRONTEND_SECTIONS =
            EnumSet.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.CSHARP);

    /** Resolves repository and commit from the deployment pins. */
    private final BaseTemplateResolver resolver;

    /** Global base template repository. */
    private final String globalRepository;

    /** Global base template commit. */
    private final String globalCommitSha;

    /** Reads files at a commit. */
    private final FilesAtCommit files;

    /**
     * Creates the adapter for the application.
     * @param baseTemplateResolver the pin resolver
     * @param git the Git properties holding the global base template
     * @param workspace reads the template files
     */
    @Autowired
    public PinnedComponentTemplateSources(BaseTemplateResolver baseTemplateResolver, WorkspaceGitProperties git,
            WorkspaceService workspace) {
        this(baseTemplateResolver, git.getGithub().getBaseTemplateRepository(),
                git.getGithub().getBaseTemplateCommitSha(), (repository, commitSha, organizationId) ->
                        workspace.getBaseTemplateFiles(
                                workspace.resolveTemplateSource(organizationId).asCourseConfig(), repository,
                                commitSha));
    }

    /**
     * Creates the adapter.
     * @param baseTemplateResolver the pin resolver
     * @param globalBaseRepository the global base template repository
     * @param globalBaseCommitSha the global base template commit
     * @param filesAtCommit reads the files at a commit
     */
    public PinnedComponentTemplateSources(BaseTemplateResolver baseTemplateResolver, String globalBaseRepository,
            String globalBaseCommitSha, FilesAtCommit filesAtCommit) {
        this.resolver = baseTemplateResolver;
        this.globalRepository = globalBaseRepository;
        this.globalCommitSha = globalBaseCommitSha;
        this.files = filesAtCommit;
    }

    /**
     * Finds the template for a technology and function, reading the frontend section of the backend language the
     * challenge runs instead of assuming Java. Only Java and C# have a frontend section; any other language (or none)
     * keeps the Java composite as the language-neutral default. A language that has a section never falls back: an
     * empty pin there is reported unavailable instead of handing a C# challenge a Java project.
     * @param technologyId catalog technology id
     * @param function the function of the component
     * @param backendLanguage language of the backend the frontend belongs to, null when unknown
     * @return a verified source, or an unavailable one with its code and reason
     */
    @Override
    public TemplateSource resolve(String technologyId, ExecutionFunction function,
            ProgrammingLanguage backendLanguage) {
        FrontendKind frontend = function == ExecutionFunction.FRONTEND ? frontendOf(technologyId) : FrontendKind.NONE;
        ProgrammingLanguage language = function == ExecutionFunction.FRONTEND
                ? frontendSectionOf(backendLanguage)
                : languageOf(technologyId);
        if (function == ExecutionFunction.FRONTEND && frontend == FrontendKind.NONE
                || function != ExecutionFunction.FRONTEND && language == null) {
            return TemplateSource.unavailable(UNSUPPORTED,
                    technologyId + " has no " + function + " template in the platform");
        }
        ResolvedBaseTemplate base;
        try {
            base = resolver.resolve(null, null, globalRepository, globalCommitSha, language, frontend);
        } catch (WorkspaceNotConfiguredException notConfigured) {
            return TemplateSource.unavailable(NOT_CONFIGURED,
                    "No template repository is configured for " + technologyId + " " + function);
        }
        if (base.commitSha() == null || !FULL_SHA.matcher(base.commitSha()).matches()) {
            return TemplateSource.unavailable(NOT_PINNED, base.repositoryUrl() + " is not pinned to a full commit"
                    + " SHA, so it is not an immutable source");
        }
        return TemplateSource.of(base.repositoryUrl(), base.commitSha(),
                frontend == FrontendKind.NONE ? "" : FRONTEND_FOLDER);
    }

    @Override
    public List<WorkspaceFile> read(TemplateSource source, java.util.UUID organizationId) {
        if (source == null || !source.verified()) {
            throw new IllegalArgumentException("Only a verified template source can be read");
        }
        return files.read(source.repository(), source.commitSha(), organizationId);
    }

    private static ProgrammingLanguage frontendSectionOf(ProgrammingLanguage backendLanguage) {
        return FRONTEND_SECTIONS.contains(backendLanguage) ? backendLanguage : ProgrammingLanguage.JAVA;
    }

    private static FrontendKind frontendOf(String technologyId) {
        try {
            FrontendKind kind = FrontendKind.valueOf(technologyId.toUpperCase(Locale.ROOT));
            return kind == FrontendKind.STATIC ? FrontendKind.NONE : kind;
        } catch (IllegalArgumentException unknown) {
            return FrontendKind.NONE;
        }
    }

    private static ProgrammingLanguage languageOf(String technologyId) {
        try {
            return ProgrammingLanguage.valueOf(technologyId.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
