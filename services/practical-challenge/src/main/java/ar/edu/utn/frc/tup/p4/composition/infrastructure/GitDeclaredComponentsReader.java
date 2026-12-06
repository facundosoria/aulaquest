package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DeclaredComponentsReader;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the private evaluation of a challenge at an exact tests commit through the institutional Git
 * configuration of its organization. A commit is immutable, so what was read is remembered for the next dispatch
 * of the same commit; a failed read is never remembered.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class GitDeclaredComponentsReader implements DeclaredComponentsReader {

    /** How many commits are remembered. */
    private static final int REMEMBERED = 256;

    /** Challenge rows. */
    private final PracticalChallengeJpaRepository challenges;

    /** Institutional template Git configuration, owned by Backoffice. */
    private final OrganizationGitRepositoryConfigPort organizationConfigs;

    /** Resolves the Git provider adapter. */
    private final GitProviderFactory providers;

    /** What was read, by challenge and commit, in least recently used order. */
    private final Map<String, Optional<List<String>>> remembered = new LinkedHashMap<>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Optional<List<String>>> eldest) {
            return size() > REMEMBERED;
        }
    };

    /**
     * Creates the reader.
     * @param challengeRows the challenge rows
     * @param organizationGitConfigs the institutional template Git configuration
     * @param gitProviders the Git provider adapters
     */
    public GitDeclaredComponentsReader(PracticalChallengeJpaRepository challengeRows,
            OrganizationGitRepositoryConfigPort organizationGitConfigs, GitProviderFactory gitProviders) {
        this.challenges = challengeRows;
        this.organizationConfigs = organizationGitConfigs;
        this.providers = gitProviders;
    }

    @Override
    public Optional<List<String>> declaredAt(String challengeId, String testsSha) {
        if (challengeId == null || testsSha == null || testsSha.isBlank()) {
            return Optional.empty();
        }
        String key = challengeId + '@' + testsSha;
        synchronized (remembered) {
            Optional<List<String>> known = remembered.get(key);
            if (known != null) {
                return known;
            }
        }
        Optional<List<String>> read = read(challengeId, testsSha);
        synchronized (remembered) {
            remembered.put(key, read);
        }
        return read;
    }

    private Optional<List<String>> read(String challengeId, String testsSha) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId).orElse(null);
        if (challenge == null || challenge.getRepositoryUrl() == null || challenge.getRepositoryUrl().isBlank()) {
            return Optional.empty();
        }
        GitCourseConfig config = organizationConfigs.resolve(challenge.getOrganizationId()).asCourseConfig();
        List<WorkspaceFile> files = providers.getProvider(config.providerType())
                .getRepositoryFiles(config, challenge.getRepositoryUrl(), testsSha);
        return SuiteToComponentDerivation.declaredComponents(files == null ? List.of() : files);
    }
}
