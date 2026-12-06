package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import java.util.List;

/**
 * Guard of the composite templates, which ship their private tests on the {@code tests} branch of the base they are
 * generated from. A challenge generated from such a base whose tests branch is empty would be READY and then fail
 * every save with {@code incomplete-challenge-content}, so provisioning refuses it instead and names the repository
 * and the missing files. The rule is the one the save and the publication use
 * ({@link WorkspaceService#missingContentOf}); only the pieces that live on the tests branch count here, because the
 * public ones are certified by their own steps.
 */
@SuppressWarnings("PMD.CommentSize")
final class CompositePrivateTests {

    /** Prefix of every private piece in the list of missing files. */
    private static final String PRIVATE_PREFIX = "tests/";

    private CompositePrivateTests() {
    }

    /**
     * Tells whether a challenge is a composite that did not name a web stack: its template is generated from a
     * composite base repository that carries the tests, not laid out afterwards by a stack.
     * @param challenge the challenge
     * @return true for a challenge with a frontend and no stack
     */
    static boolean isStacklessComposite(PracticalChallengeEntity challenge) {
        ChallengeTypeEntity type = challenge.getChallengeType();
        FrontendKind kind = type == null ? null : type.getFrontendKind();
        boolean stacked = challenge.getStackId() != null && !challenge.getStackId().isBlank();
        return !stacked && kind != null && kind != FrontendKind.NONE;
    }

    /**
     * Fails when the commits do not hold the private files the challenge needs.
     * @param workspaceService the service that owns the completeness rule
     * @param provider the provider that reads the repository
     * @param courseConfig the Git configuration
     * @param challenge the challenge the content is for
     * @param repositoryUrl the repository that holds the commits
     * @param mainSha the main commit
     * @param testsSha the tests commit
     * @throws WorkspaceNotConfiguredException when private files are missing, which no retry can fix
     */
    static void require(WorkspaceService workspaceService, GitProviderPort provider, GitCourseConfig courseConfig,
            PracticalChallengeEntity challenge, String repositoryUrl, String mainSha, String testsSha) {
        List<WorkspaceFile> main = provider.getRepositoryFiles(courseConfig, repositoryUrl, mainSha);
        List<WorkspaceFile> tests = provider.getRepositoryFiles(courseConfig, repositoryUrl, testsSha);
        List<String> missing = workspaceService.missingContentOf(challenge, main, tests).stream()
                .filter(piece -> piece.startsWith(PRIVATE_PREFIX)).toList();
        if (!missing.isEmpty()) {
            throw new WorkspaceNotConfiguredException("The composite template " + repositoryUrl
                    + " has no complete tests branch; missing: " + String.join(", ", missing));
        }
    }
}
