package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Tells whether one concrete combination (challenge type, language, frontend) can be created in this deployment.
 * It asks the same questions challenge creation asks, with the same sources: whether the stack can compose the
 * frontend, and whether {@link BaseTemplateResolver} finds a base template using the template bound to the
 * challenge type first. The catalog publishes the answer per combination and creation enforces it, so the two
 * cannot disagree. A language-level answer would be wrong for a partially bound language, which is why this
 * works per combination.
 *
 * <p>Reads never create rows: a combination that was never used is judged on the deployment settings alone.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChallengeCompositionAvailability {

    /** Which frontends the configured stack can compose; null when the stack is not wired (mock mode). */
    private final FrontendStackAvailabilityPort stacks;

    /** Language settings and shipped pairs. */
    private final ToolchainProperties templateSettings;

    /** The template resolution creation uses. */
    private final BaseTemplateResolver resolver;

    /** Persisted challenge-type bindings; null when the deployment has no catalog to read. */
    private final PracticalChallengeCatalog challengeTypes;

    /** Module properties that carry the global Java base template; null when absent. */
    private final WorkspaceGitProperties gitProperties;

    /**
     * Creates the evaluator from the deployment beans.
     * @param stackAvailability the frontend stack availability, absent when the assessment mocks are on
     * @param templates the language template settings
     * @param catalog the persisted challenge-type bindings
     * @param git the module properties that carry the global base template
     */
    @Autowired
    public ChallengeCompositionAvailability(ObjectProvider<FrontendStackAvailabilityPort> stackAvailability,
            ObjectProvider<ToolchainProperties> templates, ObjectProvider<PracticalChallengeCatalog> catalog,
            ObjectProvider<WorkspaceGitProperties> git) {
        this(stackAvailability.getIfAvailable(), templates.getIfAvailable(ToolchainProperties::none),
                catalog.getIfAvailable(), git.getIfAvailable());
    }

    /**
     * Creates the evaluator with explicit collaborators.
     * @param stackAvailability the frontend stack availability, null when the stack is not wired
     * @param templates the language template settings
     * @param catalog the persisted challenge-type bindings, null when absent
     * @param git the module properties that carry the global base template, null when absent
     */
    public ChallengeCompositionAvailability(FrontendStackAvailabilityPort stackAvailability,
            ToolchainProperties templates, PracticalChallengeCatalog catalog, WorkspaceGitProperties git) {
        this.stacks = stackAvailability;
        this.templateSettings = templates;
        this.resolver = new BaseTemplateResolver(templates);
        this.challengeTypes = catalog;
        this.gitProperties = git;
    }

    /**
     * Checks that the configured stack can compose the frontend. With no stack wired the check cannot tell and
     * does not reject, which keeps the mock and demo modes as they were.
     * @param language the backend language
     * @param frontendKind the frontend next to it, null means none
     * @return the reason it cannot be composed, empty when it can or when there is no frontend
     */
    public Optional<String> composabilityProblem(ProgrammingLanguage language, FrontendKind frontendKind) {
        Optional<String> retired = PracticalChallengeCatalog.retiredFrontendProblem(frontendKind);
        if (retired.isPresent()) {
            return retired;
        }
        if (frontendKind == null || frontendKind == FrontendKind.NONE || stacks == null) {
            return Optional.empty();
        }
        if (!PracticalChallengeCatalog.supportsFrontend(language)) {
            return Optional.of("The " + label(frontendKind)
                    + " frontend requires a backend language that runs a frontend: Java or C#");
        }
        return stacks.availableFrontendKinds(language).contains(frontendKind) ? Optional.empty()
                : Optional.of(label(frontendKind) + " frontend stack is not configured for composition");
    }

    /**
     * Checks that a base template resolves for a combination, with the resolution creation performs.
     * @param type the challenge type
     * @param language the language
     * @param frontendKind the frontend next to it, null means none
     * @return the reason no template resolves, empty when one does
     */
    public Optional<String> templateProblem(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontendKind) {
        FrontendKind kind = frontendKind == null ? FrontendKind.NONE : frontendKind;
        boolean consultsBindings = kind == FrontendKind.NONE || PracticalChallengeCatalog.supportsFrontend(language);
        Optional<ChallengeTypeEntity> bound = challengeTypes == null || !consultsBindings ? Optional.empty()
                : challengeTypes.findType(type, language, kind);
        String repository = bound.map(ChallengeTypeEntity::getTemplateRepositoryUrl).orElse(null);
        String commit = bound.map(ChallengeTypeEntity::getTemplateVersionCommitSha).orElse(null);
        String globalRepository = gitProperties == null ? null : gitProperties.getGithub().getBaseTemplateRepository();
        String globalCommit = gitProperties == null ? null : gitProperties.getGithub().getBaseTemplateCommitSha();
        try {
            if (kind == FrontendKind.NONE) {
                resolver.resolve(repository, commit, globalRepository, globalCommit, language.templateLanguage(),
                        kind);
            } else {
                resolver.resolveSelectedFrontend(repository, commit, globalRepository, globalCommit,
                        language.templateLanguage(), kind);
            }
            return Optional.empty();
        } catch (WorkspaceNotConfiguredException unresolved) {
            return Optional.of(templateReason(language, kind));
        }
    }

    /**
     * The first reason a combination cannot be created, composition before template. This is the answer the
     * catalog publishes, so a frontend with no wired stack is reported as not composable instead of being given
     * the benefit of the doubt that {@link #composabilityProblem} gives at creation.
     * @param type the challenge type
     * @param language the language
     * @param frontendKind the frontend next to it, null means none
     * @return the reason, empty when the combination can be created
     */
    public Optional<String> unavailableReason(ChallengeType type, ProgrammingLanguage language,
            FrontendKind frontendKind) {
        Optional<String> noFrontend = PracticalChallengeCatalog.frontendProblem(type, frontendKind);
        if (noFrontend.isPresent()) {
            return noFrontend;
        }
        if (type == ChallengeType.VIRTUAL_PEER_CODE_REVIEW) {
            // A VPCR has no repository, template or grading run, so no template can make it unavailable.
            return Optional.empty();
        }
        boolean noStack = stacks == null && frontendKind != null && frontendKind != FrontendKind.NONE;
        Optional<String> composition = noStack
                ? Optional.of(label(frontendKind) + " frontend stack is not configured for composition")
                : composabilityProblem(language, frontendKind);
        return composition.isPresent() ? composition : templateProblem(type, language, frontendKind);
    }

    /**
     * Checks that the application persistence of a challenge can be built. H2 needs a Java plus H2 base template that
     * the deployment names and pins ({@code app.toolchain.java.h2.base-template-*}); without it H2 is refused instead of
     * created on a template that has no H2.
     * @param persistenceKind the persistence, null means none
     * @return the reason it cannot be built, empty for none
     */
    public Optional<String> persistenceProblem(PersistenceKind persistenceKind) {
        return persistenceProblem(persistenceKind, FrontendKind.NONE);
    }

    /**
     * Checks the persistence of a challenge together with its frontend. A Java plus H2 template exists only without a
     * frontend: a frontend composite with H2 would need a pin of its own, which no deployment setting names.
     * @param persistenceKind the persistence, null means none
     * @param frontendKind the frontend next to it, null means none
     * @return the reason it cannot be built, empty when it can
     */
    public Optional<String> persistenceProblem(PersistenceKind persistenceKind, FrontendKind frontendKind) {
        if (persistenceKind == null) {
            return Optional.empty();
        }
        if (templateSettings.h2PinIncomplete(ProgrammingLanguage.JAVA)) {
            return Optional.of("The Java plus H2 base template pin is incomplete: repository and a 40-character"
                    + " commit must be set together");
        }
        if (templateSettings.h2BaseTemplateRepository(ProgrammingLanguage.JAVA).isEmpty()) {
            return Optional.of("H2 persistence needs a verified Java plus H2 base template, and none is configured");
        }
        return frontendKind == null || frontendKind == FrontendKind.NONE ? Optional.empty()
                : Optional.of("H2 persistence with a " + label(frontendKind)
                        + " frontend needs a verified base template of its own, and none is configured");
    }

    // Published to students and professors, so it names the combination and never a configuration key.
    private String templateReason(ProgrammingLanguage language, FrontendKind kind) {
        ProgrammingLanguage templateLanguage = language.templateLanguage();
        if (templateLanguage == ProgrammingLanguage.CSHARP) {
            return (kind == FrontendKind.NONE ? "The C# base template" : label(kind) + " frontend base template")
                    + " is not configured for this challenge type";
        }
        if (kind == FrontendKind.NONE && templateSettings.baseTemplate(templateLanguage).incomplete()) {
            return templateLanguage.displayName()
                    + " base template pin is incomplete: repository and commit must be set together";
        }
        return (kind == FrontendKind.NONE ? templateLanguage.displayName() : label(kind))
                + " base template is not configured for this challenge type";
    }

    private static String label(FrontendKind kind) {
        return switch (kind) {
            case JAVASCRIPT -> "JavaScript";
            case TYPESCRIPT -> "TypeScript";
            case ANGULAR -> "Angular";
            case STATIC -> "Static";
            case NONE -> "No";
        };
    }
}
