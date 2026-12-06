package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer.SanitizedTemplate;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.StackCompositionSeed;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Lays out the repository generated from a web stack template as the initial composition of the challenge describes
 * it: the whole stack tree under the root of its BACKEND component and, when the challenge also selects a frontend,
 * the {@code frontend/} subtree of the pinned frontend template at the same paths. It owns no state beyond the
 * collaborators it is built with, so the provisioning job keeps its own size and the retry rules stay in one place.
 */
@SuppressWarnings("PMD.CommentSize")
final class StackTemplateLayouter {

    /** Message of the commit that lays the generated stack tree out under its component root. */
    private static final String LAYOUT_COMMIT_MESSAGE = "Lay out the stack template under its component root";

    /** Message of the commit that moves the hidden tests of the tests branch under the backend component. */
    private static final String HIDDEN_TESTS_COMMIT_MESSAGE =
            "Move the hidden tests of the stack template under its backend component";

    /** Author name of the platform commits, the same identity the sanitizer uses. */
    private static final String PLATFORM_AUTHOR_NAME = "Platform";

    /** Author email of the platform commits, the same identity the sanitizer uses. */
    private static final String PLATFORM_AUTHOR_EMAIL = "platform@localhost";

    /** Frontend content of a challenge that selected no frontend. */
    private static final FrontendSource NO_FRONTEND = new FrontendSource(List.of(), null);

    /** Resolves the pinned template of a language frontend. */
    private final BaseTemplateResolver baseTemplateResolver;

    /** Module properties, source of the global base template. */
    private final WorkspaceGitProperties gitProperties;

    /** Tells whether a path is private template content that must stay where the sanitizer finds it. */
    private final Predicate<String> isProtectedPath;

    /** Derives the composition of the challenge from the laid out tree; null when none is wired. */
    private final StackCompositionSeed compositionSeed;

    /**
     * Creates the layouter.
     * @param resolver resolves the pinned frontend template
     * @param properties module properties, source of the global base template
     * @param protectedPath tells whether a repository path is private template content
     * @param seed derives the version 2 composition of the challenge, null to leave it to the professor
     */
    StackTemplateLayouter(BaseTemplateResolver resolver, WorkspaceGitProperties properties,
            Predicate<String> protectedPath, StackCompositionSeed seed) {
        this.baseTemplateResolver = resolver;
        this.gitProperties = properties;
        this.isProtectedPath = protectedPath;
        this.compositionSeed = seed;
    }

    /**
     * Resolves the pinned template of the frontend of a stack challenge. It runs before the repository is
     * generated, so a challenge whose frontend template is not pinned is refused with a message naming the pin
     * instead of producing a repository without its frontend.
     * @param language the backend language of the challenge, whose frontend section holds the pin
     * @param frontendKind the frontend of the challenge, {@link FrontendKind#NONE} when it has none
     * @return the pinned frontend template, empty when the challenge has no frontend
     * @throws WorkspaceNotConfiguredException naming the missing member of the pin
     */
    Optional<ResolvedBaseTemplate> frontendTemplate(ProgrammingLanguage language, FrontendKind frontendKind) {
        if (frontendKind == FrontendKind.NONE) {
            return Optional.empty();
        }
        ResolvedBaseTemplate template = baseTemplateResolver.resolve(null, null,
                gitProperties.getGithub().getBaseTemplateRepository(),
                gitProperties.getGithub().getBaseTemplateCommitSha(), language, frontendKind);
        if (template.commitSha() == null || template.commitSha().isBlank()) {
            throw new WorkspaceNotConfiguredException(
                    StackTemplateLayout.frontendPin(language, frontendKind, StackTemplateLayout.COMMIT_MEMBER)
                            + " is not configured");
        }
        return Optional.of(template);
    }

    /**
     * Lays the generated tree out and commits both trees in one commit. A retried run finds nothing left to move,
     * so the operation is idempotent. A generated repository with no file at all means the pinned template
     * contributed nothing, so it is refused instead of being reported as laid out: a challenge whose template is
     * empty would reach READY and hand the student an empty workspace.
     * @param provider the resolved provider adapter
     * @param courseConfig the course Git configuration
     * @param templateRepository the generated template repository
     * @param target the stack, language and frontend of the challenge, named in the refusals
     * @param frontendTemplate the pinned frontend template, empty when the challenge has no frontend
     * @param renew renews the current provisioning claim
     * @return the resulting head of main, or null after losing the claim
     * @throws WorkspaceNotConfiguredException when the generated repository has no file
     */
    String apply(GitProviderPort provider, GitCourseConfig courseConfig, WorkspaceRepository templateRepository,
            Target target, Optional<ResolvedBaseTemplate> frontendTemplate, BooleanSupplier renew) {
        List<WorkspaceFile> current = provider.getRepositoryFiles(courseConfig, templateRepository.httpUrl(),
                templateRepository.headCommitSha());
        if (current.isEmpty()) {
            throw new WorkspaceNotConfiguredException("The stack " + target.stackId()
                    + " generated an empty repository " + templateRepository.httpUrl() + " at "
                    + templateRepository.headCommitSha() + ": the pinned template contributed no file");
        }
        StackTemplateLayout.Layout layout = StackTemplateLayout.underBackendRoot(current, isProtectedPath);
        FrontendSource source = frontendTemplate
                .map(template -> frontendSource(provider, courseConfig, target, template))
                .orElse(NO_FRONTEND);
        List<WorkspaceFile> frontend = StackTemplateLayout.absent(source.subtree(), current);
        StackTemplateLayout.Layout hiddenTests = StackTemplateLayout.hiddenTestsUnderBackendComponent(current,
                target.language());
        List<String> deletions = new ArrayList<>(layout.deletions());
        deletions.addAll(hiddenTests.deletions());
        List<WorkspaceFile> additions = new ArrayList<>(layout.additions());
        additions.addAll(hiddenTests.additions());
        additions.addAll(frontend);
        additions.addAll(GeneratedRepositoryGitignore.composedRoot(current, source.rootGitignore(),
                target.language(), GeneratedRepositoryGitignore.hasPackageJson(source.subtree())));
        additions.addAll(compositionFiles(target, current, deletions, additions));
        if (additions.isEmpty() && deletions.isEmpty()) {
            return templateRepository.headCommitSha();
        }
        if (!renew.getAsBoolean()) {
            return null;
        }
        CommitCommand command = new CommitCommand(WorkspaceService.MAIN_BRANCH, LAYOUT_COMMIT_MESSAGE,
                PLATFORM_AUTHOR_NAME, PLATFORM_AUTHOR_EMAIL, additions, deletions);
        return provider.commitCode(courseConfig, templateRepository.httpUrl(), command).commitSha();
    }

    /**
     * Moves the classic hidden tests the {@code tests} branch carries under the backend component. The provider
     * copies the {@code tests} branch of the stack template into the generated repository unchanged, and
     * {@link #apply} only lays out {@code main}, so without this step the class the grading file selects stays at
     * the classic path while the grading contract maps its suite to the component. It runs after the sanitizer and
     * before the grading contract, with a compare-and-swap on the tests commit the sanitizer left, and commits
     * nothing when there is nothing to move, so a retried run keeps the same head.
     * @param provider the resolved provider adapter
     * @param courseConfig the course Git configuration
     * @param repositoryUrl the generated template repository
     * @param sanitized the commits the sanitizer left
     * @param language the backend language of the challenge
     * @param renew renews the current provisioning claim
     * @return the commits to continue with, with the new tests commit when something moved; null after losing the
     *         claim
     * @throws HiddenTestRelocationConflictException when the component already holds a different file at a path
     */
    SanitizedTemplate relocateTestsBranchHiddenTests(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryUrl, SanitizedTemplate sanitized, ProgrammingLanguage language, BooleanSupplier renew) {
        String testsSha = sanitized.testsSha();
        List<WorkspaceFile> tests = provider.getRepositoryFiles(courseConfig, repositoryUrl, testsSha);
        StackTemplateLayout.Layout relocation =
                StackTemplateLayout.testsBranchHiddenTestsUnderBackendComponent(tests, language);
        if (relocation.isEmpty()) {
            return sanitized;
        }
        if (!renew.getAsBoolean()) {
            return null;
        }
        CommitCommand command = new CommitCommand(WorkspaceService.TESTS_BRANCH, HIDDEN_TESTS_COMMIT_MESSAGE,
                PLATFORM_AUTHOR_NAME, PLATFORM_AUTHOR_EMAIL, relocation.additions(), relocation.deletions());
        PreparedCommit prepared = provider.prepareCommit(courseConfig, repositoryUrl, testsSha, command);
        if (!renew.getAsBoolean()) {
            return null;
        }
        return new SanitizedTemplate(sanitized.mainSha(), provider.updateRefCas(courseConfig, repositoryUrl,
                WorkspaceService.TESTS_BRANCH, testsSha, prepared.commitSha()).commitSha());
    }

    /**
     * Derives the composition files of the challenge from the tree this commit leaves behind. Nothing is derived
     * when no seed is wired or the tree already carries a composition.
     * @param target the stack, language and frontend of the challenge
     * @param current the files the generated tree has before the layout
     * @param deletions the original paths the layout removes
     * @param additions the files the layout adds
     * @return the composition and evaluation files, or an empty list
     */
    private List<WorkspaceFile> compositionFiles(Target target, List<WorkspaceFile> current, List<String> deletions,
            List<WorkspaceFile> additions) {
        if (compositionSeed == null) {
            return List.of();
        }
        Set<String> paths = new HashSet<>();
        current.forEach(file -> paths.add(file.path()));
        paths.removeAll(deletions);
        additions.forEach(file -> paths.add(file.path()));
        return compositionSeed.files(target.stackId(), target.language(), target.frontendKind(), paths);
    }

    /**
     * Reads the {@code frontend/} subtree and the root ignore file of the pinned frontend template. A template with
     * no frontend folder is refused, because committing nothing would silently produce a challenge without the
     * frontend it declared. The root ignore file is read here because only the frontend subtree used to be copied,
     * which left the generated repository without the npm rules of the template.
     * @param provider the resolved provider adapter
     * @param courseConfig the course Git configuration
     * @param target the stack, language and frontend of the challenge, named in the refusal
     * @param frontendTemplate the pinned frontend template
     * @return the frontend subtree and the root ignore file of the template
     * @throws WorkspaceNotConfiguredException naming the pin when the template has no frontend folder
     */
    private FrontendSource frontendSource(GitProviderPort provider, GitCourseConfig courseConfig,
            Target target, ResolvedBaseTemplate frontendTemplate) {
        List<WorkspaceFile> sourceFiles = provider.getRepositoryFiles(courseConfig,
                frontendTemplate.repositoryUrl(), frontendTemplate.commitSha());
        List<WorkspaceFile> subtree = StackTemplateLayout.frontendSubtree(sourceFiles);
        if (subtree.isEmpty()) {
            throw new WorkspaceNotConfiguredException(
                    StackTemplateLayout.frontendPin(target.language(), target.frontendKind(),
                            StackTemplateLayout.REPOSITORY_MEMBER)
                            + " (" + frontendTemplate.repositoryUrl() + ") has no frontend/ folder at "
                            + frontendTemplate.commitSha());
        }
        String rootGitignore = sourceFiles.stream()
                .filter(file -> GeneratedRepositoryGitignore.ROOT_PATH.equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElse(null);
        return new FrontendSource(subtree, rootGitignore);
    }

    /**
     * The content of the pinned frontend template the layout needs.
     * @param subtree the files under {@code frontend/}
     * @param rootGitignore the root ignore file of the template, null when it has none
     */
    private record FrontendSource(List<WorkspaceFile> subtree, String rootGitignore) {
    }

    /**
     * The challenge facts the layout names in its refusals.
     * @param stackId the stack the challenge was created with
     * @param language the backend language of the challenge
     * @param frontendKind the frontend of the challenge
     */
    record Target(String stackId, ProgrammingLanguage language, FrontendKind frontendKind) {
    }
}
