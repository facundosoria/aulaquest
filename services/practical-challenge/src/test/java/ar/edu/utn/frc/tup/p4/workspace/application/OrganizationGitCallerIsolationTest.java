package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Callers resolve the institutional template source from their persisted tenant. */
class OrganizationGitCallerIsolationTest {

    private static final UUID ORGANIZATION_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ORGANIZATION_B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final OrganizationGitRepositoryConfigPort port = mock(OrganizationGitRepositoryConfigPort.class);
    private WorkspaceService service;

    @BeforeEach
    void setUp() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setEditorRoot("");
        service = new WorkspaceService(mock(GitProviderFactory.class), mock(CourseGitConfigPort.class),
                new WorkspaceAttemptGuard(properties), properties,
                new WorkspaceRetryPolicy(0, millis -> { }, () -> 0L), mock(AttemptJpaRepository.class),
                mock(PracticalChallengeJpaRepository.class), mock(EventPublisher.class),
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(TeachingCourseAccessPolicy.class), mock(ChallengeAccessPolicy.class),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), mock(TemplateWriteCoordinator.class),
                mock(TemplateRefReader.class), mock(BugFixPreviewSaveGuard.class),
                mock(ProfessorIdentityProvider.class));
        service.setOrganizationGitRepositoryConfigPort(port);
        when(port.resolve(ORGANIZATION_A)).thenReturn(config("org-a"));
        when(port.resolve(ORGANIZATION_B)).thenReturn(config("org-b"));
    }

    @Test
    void routesEachPersistedOrganizationToItsOwnConfiguration() {
        assertThat(service.resolveTemplateSource(ORGANIZATION_A).organization()).isEqualTo("org-a");
        assertThat(service.resolveTemplateSource(ORGANIZATION_B).organization()).isEqualTo("org-b");
    }

    @Test
    void aMissingTenantFailsClosedWithoutResolvingAConfiguration() {
        assertThatThrownBy(() -> service.resolveTemplateSource(null))
                .isInstanceOf(OrganizationGitRepositoryNotConfiguredException.class);
        verify(port, never()).resolve(null);
    }

    @Test
    void concurrentCallersKeepTheirOwnOrganizationOnTheSameInstance() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<OrganizationGitRepositoryConfig> a =
                    pool.submit(() -> service.resolveTemplateSource(ORGANIZATION_A));
            Future<OrganizationGitRepositoryConfig> b =
                    pool.submit(() -> service.resolveTemplateSource(ORGANIZATION_B));

            assertThat(a.get(5, TimeUnit.SECONDS).organization()).isEqualTo("org-a");
            assertThat(b.get(5, TimeUnit.SECONDS).organization()).isEqualTo("org-b");
            verify(port).resolve(ORGANIZATION_A);
            verify(port).resolve(ORGANIZATION_B);
        } finally {
            pool.shutdownNow();
        }
    }

    private static OrganizationGitRepositoryConfig config(String organization) {
        return new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, organization,
                URI.create("https://api.github.com"), 42L);
    }
}
