package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitAccessException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Canonical repository resolution and server-side credential scoping. */
class TeacherGitUpstreamResolverTest {

    private static final String CHALLENGE = "challenge-1";
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String STORED = "org/challenge-challenge-1-template";
    private static final String CANONICAL = "https://github.com/org/challenge-challenge-1-template";

    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
    private final OrganizationGitRepositoryConfigPort globalGitConfiguration =
            mock(OrganizationGitRepositoryConfigPort.class);
    private final GitHubInstallationTokenProvider tokens = mock(GitHubInstallationTokenProvider.class);
    private final ChallengeProvisioningGuard guard = mock(ChallengeProvisioningGuard.class);
    private TeacherGitUpstreamResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new TeacherGitUpstreamResolver(challenges, globalGitConfiguration, tokens, guard,
                new TeacherGitProperties("https://github.com", 1024, 1024, 10, 1024,
                        java.time.Duration.ofSeconds(1), java.time.Duration.ofSeconds(5), "/tmp/teacher-git"));
        when(globalGitConfiguration.resolve(any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                        "org", java.net.URI.create("https://api.github.com"), 42L));
        doNothing().when(guard).requireReady(any());
    }

    @Test
    void resolvesTheStoredRepositoryWithAScopedToken() {
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge(ProvisioningStatus.READY)));
        when(tokens.scopedInstallationToken(any(), any(), any())).thenReturn("installation-token");

        TeacherGitUpstreamRepository repository = resolver.resolve(CHALLENGE, CANONICAL);

        assertThat(repository.gitUrl()).isEqualTo("https://github.com/org/challenge-challenge-1-template.git");
        assertThat(repository.authorization()).isEqualTo("Basic eC1hY2Nlc3MtdG9rZW46aW5zdGFsbGF0aW9uLXRva2Vu");
        assertThat(repository.toString()).doesNotContain("installation-token", "github.com");
    }

    @Test
    void resolvesTheTemplateConfigurationOfThePersistedChallengeOrganization() {
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge(ProvisioningStatus.READY)));
        when(tokens.scopedInstallationToken(any(), any(), any())).thenReturn("installation-token");

        resolver.resolve(CHALLENGE, CANONICAL);

        verify(globalGitConfiguration).resolve(ORGANIZATION);
    }

    @Test
    void refusesACredentialBoundToAnotherRepository() {
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge(ProvisioningStatus.READY)));

        assertThatThrownBy(() -> resolver.resolve(CHALLENGE, "https://github.com/org/other"))
                .isInstanceOf(TeacherGitAccessException.class);
    }

    @Test
    void refusesAChallengeThatIsNotReady() {
        PracticalChallengeEntity challenge = challenge(ProvisioningStatus.PROVISIONING);
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge));
        doThrow(new RuntimeException("not ready")).when(guard).requireReady(challenge);

        assertThatThrownBy(() -> resolver.resolve(CHALLENGE, CANONICAL))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void refusesAMissingChallenge() {
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> resolver.resolve(CHALLENGE, CANONICAL))
                .isInstanceOf(TeacherGitAccessException.class);
    }

    private static PracticalChallengeEntity challenge(ProvisioningStatus status) {
        return PracticalChallengeEntity.builder()
                .id(CHALLENGE)
                .organizationId(ORGANIZATION)
                .repositoryUrl(STORED)
                .courseCohortId("cohort-1")
                .courseId("course-1")
                .provisioningStatus(status)
                .build();
    }
}
