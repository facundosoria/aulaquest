package ar.edu.utn.frc.tup.p4.workspace.support;

import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.net.URI;

/**
 * Registers the in-memory Git provider used by the full-context integration
 * tests. Tests that actually provision repositories import this configuration
 * and set {@code app.git.default-provider=local}.
 */
@TestConfiguration
public class TestGitProviderConfiguration {

    @Bean
    @Primary
    public StudentIdentityProvider testStudentIdentityProvider() {
        return studentId -> StudentIdentity.of("12345678", "test-login", "test@example.edu", null);
    }

    /**
     * Supplies the explicit professor Git identity of the integration tests so
     * they never resolve a real Users account or a synthetic author.
     * @return the deterministic test professor identity
     */
    @Bean
    @Primary
    public ProfessorIdentityProvider testProfessorIdentityProvider() {
        return professorId -> new ProfessorIdentity("test-professor", "test.professor@example.edu");
    }

    /**
     * Creates the in-memory provider adapter bean. It reports the configured
     * base template commit as the head of the generated repositories, so the
     * challenge version sha of the integration tests stays deterministic.
     * @param gitProperties the workspace Git properties
     * @return the LOCAL provider adapter
     */
    @Bean
    public GitProviderPort inMemoryGitProviderAdapter(WorkspaceGitProperties gitProperties) {
        return new InMemoryGitProviderAdapter(gitProperties.getGithub().getBaseTemplateCommitSha(),
                gitProperties.getEditorRoot());
    }

    /**
     * Supplies a deterministic global template configuration to the full
     * context so tests never call the real Backoffice adapter.
     * @return the LOCAL global configuration
     */
    @Bean
    @Primary
    public OrganizationGitRepositoryConfigPort testOrganizationGitRepositoryConfigPort() {
        return organizationId -> new OrganizationGitRepositoryConfig(GitProviderType.LOCAL, "org", URI.create("local://global"), 42L);
    }
}
