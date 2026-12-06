package ar.edu.utn.frc.tup.p4.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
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
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceAttemptGuard;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceRetryPolicy;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationService;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationStatus;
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

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The validation endpoints through the real security chain and the real authorization starter: only the professor
 * who owns the challenge reaches them; another organization, a missing challenge and a service or assessment
 * principal never reach the validation; the answers are private and are not cached.
 */
@WebMvcTest(TemplateAuthoringController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, OrganizationAccess.class,
        WorkspaceService.class, ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
class TemplateValidationHttpTest {

    private static final UUID USER = UUID.fromString("94000000-0000-4000-8000-000000000001");
    private static final UUID OWN = UUID.fromString("94000000-0000-4000-8000-000000000002");
    private static final UUID FOREIGN = UUID.fromString("94000000-0000-4000-8000-000000000003");
    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final String URL = "/api/practical-challenge/challenges/challenge/template/validation";
    private static final String PERMISSION = "practical-challenge.challenge-authoring.read";

    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties authz;
    @Autowired private PermissionCache cache;
    @MockitoBean private TemplateValidationService validation;
    @MockitoBean private OrganizationProperties organizations;
    @MockitoBean private PermissionSource permissions;
    @MockitoBean private TeachingMembershipPort teachingMemberships;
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
        when(organizations.enforced()).thenReturn(true);
        when(organizations.shadow()).thenReturn(false);
        when(challenges.findByIdWithCatalog("challenge")).thenReturn(Optional.of(challenge(MAIN, TESTS)));
        when(challenges.findById("challenge")).thenReturn(Optional.of(challenge(MAIN, TESTS)));
    }

    @ParameterizedTest
    @EnumSource(AuthzProperties.Mode.class)
    void theOwnerReadsTheStoredReportPrivatelyAndWithoutCache(AuthzProperties.Mode mode) throws Exception {
        authz.setMode(mode);
        when(validation.currentOrLatest(any())).thenReturn(Optional.of(report(MAIN, TESTS)));

        mvc.perform(read(get(URL), OWN)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.status").value("VALID_WITH_WARNINGS"))
                .andExpect(jsonPath("$.validator_version").value("1"))
                .andExpect(jsonPath("$.main_sha").value(MAIN))
                .andExpect(jsonPath("$.has_newer_commits").value(false))
                .andExpect(jsonPath("$.mainSha").doesNotExist());
    }

    @Test
    void theReportSaysWhenTheTemplateAdvancedSinceItWasValidated() throws Exception {
        when(validation.currentOrLatest(any())).thenReturn(Optional.of(report("c".repeat(40), TESTS)));

        mvc.perform(read(get(URL), OWN)).andExpect(status().isOk())
                .andExpect(jsonPath("$.has_newer_commits").value(true));
    }

    @Test
    void aTemplateThatWasNeverValidatedIsANotFoundProblem() throws Exception {
        when(validation.currentOrLatest(any())).thenReturn(Optional.empty());

        mvc.perform(read(get(URL), OWN)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRACTICAL_TEMPLATE_NOT_VALIDATED"));
    }

    @Test
    void validatingAgainValidatesTheCurrentVersionAndTheServiceKeepsItIdempotent() throws Exception {
        when(validation.revalidate(any())).thenReturn(report(MAIN, TESTS));

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(read(post(URL), OWN)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.main_sha").value(MAIN))
                    .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        }
        verify(validation, org.mockito.Mockito.times(2)).revalidate(any());
    }

    @Test
    void aTemplateWithoutACommittedVersionCannotBeValidatedYet() throws Exception {
        when(challenges.findByIdWithCatalog("challenge")).thenReturn(Optional.of(challenge(null, null)));

        mvc.perform(read(post(URL), OWN)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PRACTICAL_TEMPLATE_NOT_READY"));
        verify(validation, never()).revalidate(any());
    }

    @ParameterizedTest
    @EnumSource(AuthzProperties.Mode.class)
    void anotherOrganizationAndAMissingChallengeAreIndistinguishableAndNeverValidate(AuthzProperties.Mode mode)
            throws Exception {
        authz.setMode(mode);
        for (var method : List.of("GET", "POST")) {
            String foreign = mvc.perform(read(request(method), FOREIGN)).andExpect(status().isNotFound()).andReturn()
                    .getResponse().getContentAsString();
            when(challenges.findByIdWithCatalog("challenge")).thenReturn(Optional.empty());
            when(challenges.findById("challenge")).thenReturn(Optional.empty());
            String missing = mvc.perform(read(request(method), OWN)).andExpect(status().isNotFound()).andReturn()
                    .getResponse().getContentAsString();
            assertThat(withoutTimestamp(foreign)).isEqualTo(withoutTimestamp(missing));
            when(challenges.findByIdWithCatalog("challenge")).thenReturn(Optional.of(challenge(MAIN, TESTS)));
            when(challenges.findById("challenge")).thenReturn(Optional.of(challenge(MAIN, TESTS)));
        }
        verifyNoInteractions(validation, provider, providerFactory);
    }

    @ParameterizedTest
    @EnumSource(AuthzProperties.Mode.class)
    void serviceAndAssessmentPrincipalsNeverReachTheValidation(AuthzProperties.Mode mode) throws Exception {
        authz.setMode(mode);
        for (var method : List.of("GET", "POST")) {
            mvc.perform(request(method).header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                            .header(IdentityHeaders.SERVICE_ID, "challenges-service")
                            .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                            .header(IdentityHeaders.ORGANIZATION_ID, OWN.toString()))
                    .andExpect(status().isForbidden());
            // Un token de assessment solo vale en el namespace de assessment: en cualquier otra ruta no autentica.
            mvc.perform(request(method).header(IdentityHeaders.PRINCIPAL_TYPE, "assessment")
                            .header(IdentityHeaders.ATTEMPT_ID, USER.toString())
                            .header(IdentityHeaders.ASSESSMENT_SCOPES, "PERSON,ROLE_PERSON,ADMIN,PROFESSOR")
                            .header(IdentityHeaders.ORGANIZATION_ID, OWN.toString()))
                    .andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(validation, challenges);
    }

    @Test
    void withoutThePermissionNothingIsLookedUp() throws Exception {
        MockHttpServletRequestBuilder request = read(get(URL), OWN);
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, OWN, 1, Set.of()));

        mvc.perform(request).andExpect(status().isForbidden());

        verifyNoInteractions(validation, challenges);
    }

    @Test
    void aStudentRoleIsRefusedEvenWhenThePermissionRolloutIsOff() throws Exception {
        authz.setMode(AuthzProperties.Mode.OFF);

        cache.invalidateAll();
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, OWN, 1, Set.of(PERMISSION)));

        mvc.perform(get(URL).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, USER.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, OWN.toString()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(validation);
    }

    private MockHttpServletRequestBuilder request(String method) {
        return "GET".equals(method) ? get(URL) : post(URL);
    }

    private MockHttpServletRequestBuilder read(MockHttpServletRequestBuilder request, UUID organization) {
        cache.invalidateAll();
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, organization, 1, Set.of(PERMISSION)));
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, USER.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, organization.toString());
    }

    private static PracticalChallengeEntity challenge(String main, String tests) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge").organizationId(OWN)
                .userCreatorId(USER.toString()).repositoryUrl("https://github.com/org/template")
                .provisioningStatus(ProvisioningStatus.READY).build();
        challenge.recordVersionCommitSha(main);
        challenge.recordTestsVersionCommitSha(tests);
        return challenge;
    }

    private static TemplateValidationReport report(String main, String tests) {
        return new TemplateValidationReport(ValidationStatus.VALID_WITH_WARNINGS, "1", main, tests, 4, 200, 0, 0, 1,
                List.of(), List.of(), Instant.parse("2026-10-29T12:00:00Z"));
    }

    private static String withoutTimestamp(String problem) {
        return problem.replaceAll("\"timestamp\":\"[^\"]*\"", "\"timestamp\":\"ignored\"");
    }
}
