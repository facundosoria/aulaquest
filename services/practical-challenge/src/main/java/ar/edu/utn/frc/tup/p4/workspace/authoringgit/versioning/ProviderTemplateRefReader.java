package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitBranchRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the authoritative full branch map of a challenge template from the
 * provider. The repository is always resolved server-side from the challenge
 * row, never from a client-supplied URL.
 */
@Service
@RequiredArgsConstructor
public class ProviderTemplateRefReader implements TemplateRefReader {

    /** Challenge rows, source of the canonical repository. */
    private final PracticalChallengeJpaRepository challenges;

    /** Institutional template Git configuration source owned by Backoffice. */
    private final OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort;

    /** Resolves the provider adapter. */
    private final GitProviderFactory providerFactory;

    /** Refuses a challenge whose repository does not exist yet. */
    private final ChallengeProvisioningGuard provisioningGuard;

    /**
     * {@inheritDoc}
     */
    @Override
    public TemplateRefMap readBranchRefs(String challengeId) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
        provisioningGuard.requireReady(challenge);
        GitCourseConfig courseConfig = organizationGitRepositoryConfigPort
                .resolve(challenge.getOrganizationId()).asCourseConfig();
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        List<GitBranchRef> refs = provider.listBranchRefs(courseConfig, challenge.getRepositoryUrl());
        Map<String, String> map = new LinkedHashMap<>();
        refs.forEach(ref -> map.put(ref.refName(), ref.commitSha()));
        return new TemplateRefMap(map);
    }
}
