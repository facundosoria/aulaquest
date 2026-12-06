package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.dispatch.WebStackNotDispatchableException;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Hands the delivered code of an attempt to the sandbox again, against the tests the challenge has now, under an
 * identity of its own.
 *
 * <p>The sandbox keys a run on the idempotency key and on the pair of attempt label and commit, and answers a
 * conflict when the same pair arrives with other content. The first dispatch of an attempt is therefore pinned and
 * cannot be repeated with other tests. A retest uses a label of its own ({@code retest:<item>}) for both, so it is
 * a new run: same repository and same delivered commit, new tests. The result is correlated by the id of the
 * execution, which is how the ordinary result processing finds the correction it belongs to.
 *
 * <p>A retest follows the same stack decision as the ordinary dispatch: it sends the component stacks of the
 * frozen composition when there is one, and the grading profile the contract declares for the web stack of the
 * challenge when there is not. A challenge that declares a web stack is never sent with the console profile of its
 * language, because the service would never start.
 */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@SuppressWarnings("PMD.CommentSize")
public class RetestSandboxDispatcher {

    /** Prefix of the label and of the idempotency key of a retest run. */
    public static final String LABEL_PREFIX = "retest:";

    /** Sandbox that receives the executions. */
    private final SandboxExecutionClient sandboxClient;

    /** Sandbox client settings, such as the tests path. */
    private final SandboxClientProperties clientProperties;

    /** Toolchains, which give the sandbox profile of each language. */
    private final ToolchainRegistry toolchains;

    /** Says which component stacks of the frozen composition travel with the request. */
    private final ComponentStackDispatch componentStacks;

    /** Frozen publication an attempt is pinned to, which fixes the components it was created with. */
    private final PublishedCompositionPort publishedCompositions;

    /**
     * Creates a dispatcher that never sends component stacks and always uses the language profile, the behavior
     * before the stack decision existed.
     * @param sandbox the sandbox execution client
     * @param properties the sandbox client settings
     * @param toolchainRegistry the toolchains
     */
    public RetestSandboxDispatcher(SandboxExecutionClient sandbox, SandboxClientProperties properties,
            ToolchainRegistry toolchainRegistry) {
        this(sandbox, properties, toolchainRegistry, ComponentStackDispatch.disabled(), attempt -> Optional.empty());
    }

    /**
     * Creates the dispatcher with the stack decision of the deployment.
     * @param sandbox the sandbox execution client
     * @param properties the sandbox client settings
     * @param toolchainRegistry the toolchains
     * @param stacks decides which component stacks are sent
     * @param published frozen composition of an attempt
     */
    @Autowired
    public RetestSandboxDispatcher(SandboxExecutionClient sandbox, SandboxClientProperties properties,
            ToolchainRegistry toolchainRegistry, ComponentStackDispatch stacks,
            PublishedCompositionPort published) {
        this.sandboxClient = sandbox;
        this.clientProperties = properties;
        this.toolchains = toolchainRegistry;
        this.componentStacks = stacks;
        this.publishedCompositions = published;
    }

    /**
     * Sends the delivered code of an attempt to the sandbox. Sending the same label twice answers with the same
     * run, so a retried item never starts a second one.
     * @param attempt the attempt, with its challenge loaded
     * @param itemLabel the identity of the retest item
     * @param profile the rubric of the attempt, which names the language
     * @return the id of the execution within the sandbox
     * @throws InvalidEvaluationRequestException if the attempt lacks a repository, a commit or a cohort
     * @throws WebStackNotDispatchableException if the challenge declares a web stack and the run would be a console
     */
    public String dispatch(AttemptEntity attempt, String itemLabel, EvaluationProfile profile) {
        return dispatch(attempt, itemLabel, profile, attempt.getPracticalChallenge().getTestsVersionCommitSha());
    }

    /**
     * Sends the delivered code of an attempt to the sandbox against a fixed tests commit: the one the retest batch
     * pinned when it was asked.
     * @param attempt the attempt, with its challenge loaded
     * @param itemLabel the retest item, used as attempt label and idempotency key
     * @param profile the rubric the first grade is computed with
     * @param testsSha the tests commit to run against
     * @return the id of the execution within the sandbox
     * @throws InvalidEvaluationRequestException if the attempt lacks a repository, a commit or a cohort
     * @throws WebStackNotDispatchableException if the challenge declares a web stack and the run would be a console
     */
    public String dispatch(AttemptEntity attempt, String itemLabel, EvaluationProfile profile, String testsSha) {
        String label = LABEL_PREFIX + itemLabel;
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        Optional<PublishedComposition> published = publishedCompositions.publishedCompositionOf(attempt);
        // The retest grades with the tests commit of the challenge, which may differ from the one the publication
        // froze; the declared components are those of the evaluation at the commit that is sent.
        List<ComponentStack> stacks = componentStacks.stacksOf(published, challenge.getId(), testsSha);
        String languageProfile = languageProfileOf(profile);
        Optional<String> stackProfile = componentStacks.profileOf(published, profile.getLanguage())
                .or(() -> componentStacks.webStackProfileOf(challenge.getStackId()));
        String profileId = stackProfile.orElse(languageProfile);
        if (componentStacks.wouldGradeAWebChallengeAsAConsole(challenge.getStackId(), stacks, profileId)) {
            throw new WebStackNotDispatchableException("The challenge " + challenge.getId() + " of attempt "
                    + attempt.getId() + " declares the web stack " + challenge.getStackId()
                    + " but its grading profile is not declared by the stack contract; the retest is not sent "
                    + "instead of running the service as a console");
        }
        SandboxExecutionRequest request = SandboxExecutionRequest.builder()
                .attemptId(label)
                .profileId(profileId)
                .studentId(attempt.getStudentId())
                .courseId(required(attempt.getCourseCohortId(), "The Git cohort", attempt))
                .sourceRepo(slugOf(attempt.getRepositoryUrl()))
                .sourceSha(required(attempt.getSubmittedSha(), "The delivered commit", attempt))
                .testsRepo(slugOf(challenge.getRepositoryUrl()))
                .testsSha(required(testsSha, "The tests commit", attempt))
                .testsPath(clientProperties.getTestsPath())
                .idempotencyKey(label)
                .publicationId(stacks.isEmpty() ? null
                        : published.map(frozen -> frozen.publicationId().toString()).orElse(null))
                .publicationRevision(stacks.isEmpty() ? null
                        : published.map(PublishedComposition::publicationRevision).orElse(null))
                .componentStacks(stacks.isEmpty() ? null : stacks)
                .build();
        return sandboxClient.submitExecution(request).getExecutionId();
    }

    private String languageProfileOf(EvaluationProfile profile) {
        return toolchains.find(profile.getLanguage())
                .map(toolchain -> toolchain.descriptor().sandboxProfileId())
                .orElseThrow(() -> new InvalidEvaluationRequestException(
                        "No toolchain supports the language: " + profile.getLanguage()));
    }

    private static String required(String value, String what, AttemptEntity attempt) {
        if (value == null || value.isBlank()) {
            throw new InvalidEvaluationRequestException(what + " of attempt " + attempt.getId() + " is not recorded");
        }
        return value;
    }

    private static String slugOf(String repositoryUrl) {
        RepositorySlug slug = RepositorySlug.of(repositoryUrl);
        return slug.owner() + "/" + slug.name();
    }
}
