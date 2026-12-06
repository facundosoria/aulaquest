package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.composition.application.GradingSuiteMappingException;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer.SanitizedTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProblem;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Mode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Verdict;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Provisioning step that runs after the private content reached the {@code tests} branch. It applies the grading
 * contract to what the template and the composition seed produced and commits the {@code suite_to_component} block
 * when the composition determines it, so a generated challenge never reaches the Sandbox with half a composition.
 *
 * <p>It never blocks the provisioning: whatever else breaks the contract is logged and stays visible to the
 * teacher, because the editor save and the publication readiness reject it with the same checks. It only commits
 * under {@code GradingContractMode.ON}: {@code shadow} reports the same problems without touching the branch.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class TemplateGradingContractStep {

    /** Author of the platform commit. */
    private static final String PLATFORM_AUTHOR = "Platform";

    /** Email of the platform commit author. */
    private static final String PLATFORM_EMAIL = "platform@localhost";

    /** Commit message of the derived block. */
    static final String COMMIT_MESSAGE = "Map grading suites to the selected component";

    /** Logger of the step. */
    private static final Logger LOG = LoggerFactory.getLogger(TemplateGradingContractStep.class);

    /** The checks of the grading contract. */
    private final GradingContractService contract;

    /** Shared editor layout configuration. */
    private final WorkspaceGitProperties properties;

    /**
     * Settles the grading content of a freshly sanitized template.
     * @param provider trusted course provider
     * @param config course configuration
     * @param repositoryUrl generated private repository
     * @param sanitized the commits the sanitizer left
     * @param challenge the language and the stack of the challenge
     * @param renew renews the current provisioning claim
     * @return the commits to record, with the new tests commit when the block was committed; null after losing
     *         the claim
     */
    public SanitizedTemplate settle(GitProviderPort provider, GitCourseConfig config, String repositoryUrl,
            SanitizedTemplate sanitized, Challenge challenge, BooleanSupplier renew) {
        String testsSha = sanitized.testsSha();
        List<WorkspaceFile> tests = provider.getRepositoryFiles(config, repositoryUrl, testsSha);
        String grading = GradingContractService.contentOf(tests, ChallengeTemplateContent.GRADING_FILE);
        if (grading == null) {
            return sanitized;
        }
        List<WorkspaceFile> main = provider.getRepositoryFiles(config, repositoryUrl, sanitized.mainSha());
        String compositionPath = ChallengeTemplateContent.path(EditorRootPath.resolve(properties),
                CompositionDocument.PATH);
        Map<String, String> derived;
        try {
            // The folders decide the block; the contract only validates what they give.
            derived = SuiteToComponentDerivation.mapping(tests).orElse(null);
        } catch (GradingSuiteMappingException refused) {
            LOG.warn("GRADING_CONTRACT_UNMET repository={} problems={}", repositoryUrl, List.of(refused.code()));
            return sanitized;
        }
        Verdict verdict = contract.evaluate(new GradingContractService.Subject(challenge.language(),
                challenge.stackId(), grading, grading, GradingContractService.contentOf(tests, EvaluationDocument.PATH),
                GradingContractService.contentOf(main, compositionPath), derived), Mode.NORMALIZE);
        if (!verdict.satisfied()) {
            LOG.warn("GRADING_CONTRACT_UNMET repository={} problems={}", repositoryUrl,
                    verdict.problems().stream().map(GradingContractProblem::code).toList());
        }
        if (verdict.rewrite().isEmpty()) {
            return sanitized;
        }
        if (!renew.getAsBoolean()) {
            return null;
        }
        CommitCommand command = new CommitCommand(WorkspaceService.TESTS_BRANCH, COMMIT_MESSAGE, PLATFORM_AUTHOR,
                PLATFORM_EMAIL, List.of(new WorkspaceFile(ChallengeTemplateContent.GRADING_FILE,
                        verdict.rewrite().get())), List.of());
        PreparedCommit prepared = provider.prepareCommit(config, repositoryUrl, testsSha, command);
        if (!renew.getAsBoolean()) {
            return null;
        }
        return new SanitizedTemplate(sanitized.mainSha(), provider.updateRefCas(config, repositoryUrl,
                WorkspaceService.TESTS_BRANCH, testsSha, prepared.commitSha()).commitSha());
    }

    /**
     * What the step needs to know of the challenge.
     * @param language the language it is graded in
     * @param stackId its {@code stack_id}, may be null
     */
    public record Challenge(ProgrammingLanguage language, String stackId) {
    }
}

