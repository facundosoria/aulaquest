package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceAttemptGuard;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceRetryPolicy;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.web.TemplateAuthoringController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The real student workspace projection must reject a foreign parent before resolving Git configuration. */
@WebMvcTest(TemplateAuthoringController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, OrganizationAccess.class,
        WorkspaceService.class, ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
class StudentTemplateOrganizationHttpTest {
    private static final UUID USER = UUID.fromString("93000000-0000-4000-8000-000000000001");
    private static final UUID OWN = UUID.fromString("93000000-0000-4000-8000-000000000002");
    private static final UUID FOREIGN = UUID.fromString("93000000-0000-4000-8000-000000000003");
    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties authz;
    @Autowired private PermissionCache cache;
    @MockitoBean private OrganizationProperties organizations;
    @MockitoBean private TeachingMembershipPort teachingMemberships;
    @MockitoBean private PermissionSource permissions;
    @MockitoBean private PracticalChallengeJpaRepository challenges;
    @MockitoBean private AttemptJpaRepository attempts;
    @MockitoBean private GitProviderFactory providerFactory;
    @MockitoBean private GitProviderPort provider;
    @MockitoBean private OrganizationGitRepositoryConfigPort globalConfig;
    @MockitoBean private CourseGitConfigPort courseConfig;
    @MockitoBean private EventPublisher events;
    @MockitoBean private TeachingCourseAccessPolicy teaching;
    @MockitoBean private TemplateWriteCoordinator writes;
    @MockitoBean private TemplateRefReader refs;
    @MockitoBean private BugFixPreviewSaveGuard previews;
    @MockitoBean private ProfessorIdentityProvider professors;
    @MockitoBean private ChallengeProvisioningService provisioning;
    @MockitoBean private PlatformTransactionManager transactions;

    @TestConfiguration
    @EnableWebSecurity
    static class Configuration {
        @Bean WorkspaceGitProperties gitProperties() {
            var properties = new WorkspaceGitProperties();
            properties.setEditorRoot("");
            return properties;
        }
        @Bean WorkspaceAttemptGuard attemptGuard(WorkspaceGitProperties properties) { return new WorkspaceAttemptGuard(properties); }
        @Bean WorkspaceRetryPolicy retryPolicy(WorkspaceGitProperties properties) { return new WorkspaceRetryPolicy(properties); }
        @Bean ToolchainRegistry toolchains() { return new ToolchainRegistry(List.of(new JavaToolchainModule())); }
        @Bean TransactionTemplate transactionTemplate(PlatformTransactionManager transactions) { return new TransactionTemplate(transactions); }
    }

    @BeforeEach
    void setup() {
        authz.setMode(AuthzProperties.Mode.ON);
        mode(MultiOrgMode.ON);
        when(challenges.findById("challenge")).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id("challenge").organizationId(OWN).userCreatorId("a-different-user")
                .repositoryUrl("https://github.com/org/template").provisioningStatus(ProvisioningStatus.READY).build()));
        when(globalConfig.resolve(any())).thenReturn(new OrganizationGitRepositoryConfig(
                GitProviderType.GITHUB, "org", URI.create("https://api.github.com"), 42L));
        when(providerFactory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "organization-A-template"),
                new WorkspaceFile("tests/HiddenTest.java", "private-hidden-marker"),
                new WorkspaceFile("grading.yml", "private-grading-marker")));
    }

    @ParameterizedTest
    @EnumSource(AuthzProperties.Mode.class)
    void foreignAndMissingParentsAreIndistinguishableBeforeGit(AuthzProperties.Mode permissionMode) throws Exception {
        authz.setMode(permissionMode);
        String foreign = mvc.perform(request(FOREIGN)).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        when(challenges.findById("challenge")).thenReturn(Optional.empty());
        String missing = mvc.perform(request(OWN)).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(withoutTimestamp(foreign)).isEqualTo(withoutTimestamp(missing));
        assertNoGitAccess();
    }

    @ParameterizedTest
    @EnumSource(MultiOrgMode.class)
    void permittedStudentsKeepPublicProjectionWithoutCreatorOwnership(MultiOrgMode rollout) throws Exception {
        mode(rollout);
        for (AuthzProperties.Mode permissionMode : AuthzProperties.Mode.values()) {
            authz.setMode(permissionMode);
            String body = mvc.perform(request(OWN).param("ref", "tests"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(body).contains("organization-A-template").doesNotContain("private-hidden-marker", "private-grading-marker");
        }
        verify(provider, org.mockito.Mockito.times(3)).getFiles(any(), any(), eq("main"), eq(true));
        verifyNoInteractions(provisioning, attempts, teaching);
    }

    @Test
    void missingOrganizationIsDeniedWhenPermissionModeIsOff() throws Exception {
        authz.setMode(AuthzProperties.Mode.OFF);
        mvc.perform(request(null)).andExpect(status().isForbidden());
        assertNoGitAccess();
    }

    @Test
    void missingReadPermissionCannotReachGit() throws Exception {
        var request = request(OWN);
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, OWN, 1, Set.of()));
        mvc.perform(request).andExpect(status().isForbidden());
        verifyNoInteractions(challenges);
        assertNoGitAccess();
    }

    private void assertNoGitAccess() {
        verifyNoInteractions(provider, providerFactory, globalConfig, courseConfig, provisioning, writes, refs, events);
    }

    private void mode(MultiOrgMode mode) {
        when(organizations.enforced()).thenReturn(mode == MultiOrgMode.ON);
        when(organizations.shadow()).thenReturn(mode == MultiOrgMode.SHADOW);
    }

    private MockHttpServletRequestBuilder request(UUID organization) {
        cache.invalidateAll();
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, organization == null ? OWN : organization,
                1, Set.of("practical-challenge.challenge.read")));
        var request = get("/api/practical-challenge/challenges/challenge/template/files")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, USER.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT");
        return organization == null ? request : request.header(IdentityHeaders.ORGANIZATION_ID, organization.toString());
    }

    private static String withoutTimestamp(String problem) {
        return problem.replaceAll("\"timestamp\":\"[^\"]*\"", "\"timestamp\":\"ignored\"");
    }
}
