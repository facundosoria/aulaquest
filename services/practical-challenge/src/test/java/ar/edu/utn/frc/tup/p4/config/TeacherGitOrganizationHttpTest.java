package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandFactory;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitSerializableTransactions;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitTokenGenerator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitTokenHasher;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.TeacherGitAuthorizationController;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The real credential service must reject foreign roots before issue, metadata reads or revocation. */
@WebMvcTest(TeacherGitAuthorizationController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, OrganizationAccess.class,
        TeacherGitCredentialService.class, TeacherGitSerializableTransactions.class,
        TeacherGitTokenGenerator.class, TeacherGitTokenHasher.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
class TeacherGitOrganizationHttpTest {
    private static final UUID USER = UUID.fromString("80000000-0000-4000-8000-000000000001");
    private static final UUID OWN = UUID.fromString("80000000-0000-4000-8000-000000000002");
    private static final UUID FOREIGN = UUID.fromString("80000000-0000-4000-8000-000000000003");
    private static final UUID AUTHORIZATION = UUID.fromString("80000000-0000-4000-8000-000000000004");
    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    private static final String CHALLENGE = "challenge";
    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties authz;
    @Autowired private PermissionCache cache;
    @MockitoBean private OrganizationProperties organizations;
    @MockitoBean private TeachingMembershipPort teachingMemberships;
    @MockitoBean private PermissionSource permissions;
    @MockitoBean private PracticalChallengeJpaRepository challenges;
    @MockitoBean private TeacherGitAuthorizationJpaRepository authorizations;
    @MockitoBean private TeacherGitBootstrapJpaRepository bootstraps;
    @MockitoBean private TeacherGitCredentialGroupJpaRepository groups;
    @MockitoBean private TeacherGitCredentialActivityRecorder activity;
    @MockitoBean private TeacherGitCloneCommandFactory commands;
    @MockitoBean private PlatformTransactionManager transactions;
    private TeacherGitAuthorizationEntity authorization;

    @TestConfiguration
    @EnableWebSecurity
    static class Configuration {
        @Bean Clock clock() { return Clock.fixed(NOW, ZoneOffset.UTC); }
        @Bean TeacherGitCredentialProperties credentialProperties() {
            return new TeacherGitCredentialProperties(null, null, "https://practical.example.com", null);
        }
        @Bean ChallengeProvisioningGuard provisioningGuard() { return ChallengeProvisioningGuard.withDefaultHint(); }
    }

    @BeforeEach
    void setup() {
        authz.setMode(AuthzProperties.Mode.ON);
        mode(MultiOrgMode.ON);
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(CHALLENGE).organizationId(OWN).userCreatorId(USER.toString())
                .repositoryUrl("https://github.com/org/template").provisioningStatus(ProvisioningStatus.READY).build()));
        authorization = TeacherGitAuthorizationEntity.builder().id(AUTHORIZATION).ownerUserId(USER.toString())
                .challengeId(CHALLENGE).deviceLabel("Laptop").createdAt(NOW).expiresAt(NOW.plusSeconds(3600)).build();
        when(authorizations.findByChallengeIdAndOwnerUserIdOrderByCreatedAtDesc(CHALLENGE, USER.toString()))
                .thenReturn(List.of(authorization));
        when(authorizations.findByIdAndChallengeIdAndOwnerUserId(AUTHORIZATION, CHALLENGE, USER.toString()))
                .thenReturn(Optional.of(authorization));
        when(bootstraps.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "list", "revoke"})
    void ownOrganizationRetainsCredentialManagement(String route) throws Exception {
        mvc.perform(request(route, OWN)).andExpect(status().is(expected(route)));
        if ("create".equals(route)) {
            verify(bootstraps).save(any());
        } else if ("revoke".equals(route)) {
            assertThat(authorization.getRevokedAt()).isEqualTo(NOW);
            verify(authorizations).save(authorization);
        } else {
            verify(authorizations).findByChallengeIdAndOwnerUserIdOrderByCreatedAtDesc(CHALLENGE, USER.toString());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "list", "revoke"})
    void foreignAndMissingChallengesHaveTheSameProblemBeforeCredentialAccess(String route) throws Exception {
        String foreign = mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(endsWith("/route-not-found"))).andReturn().getResponse().getContentAsString();
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.empty());
        String missing = mvc.perform(request(route, OWN)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(foreign.replaceAll("\"timestamp\":\"[^\"]*\"", ""))
                .isEqualTo(missing.replaceAll("\"timestamp\":\"[^\"]*\"", ""));
        assertNoCredentialAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "list", "revoke"})
    void missingOrganizationIsDeniedIndependentlyOfPermissionMode(String route) throws Exception {
        authz.setMode(AuthzProperties.Mode.OFF);
        mvc.perform(request(route, null)).andExpect(status().isForbidden());
        assertNoCredentialAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "list", "revoke"})
    void ownershipRemainsRequiredInEveryOrganizationMode(String route) throws Exception {
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(CHALLENGE).organizationId(OWN).userCreatorId("another-professor").build()));
        for (MultiOrgMode mode : MultiOrgMode.values()) {
            mode(mode);
            mvc.perform(request(route, OWN)).andExpect(status().isNotFound());
        }
        assertNoCredentialAccess();
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "list", "revoke"})
    void offAndShadowRetainLegacyAccess(String route) throws Exception {
        for (MultiOrgMode mode : List.of(MultiOrgMode.OFF, MultiOrgMode.SHADOW)) {
            mode(mode);
            mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound());
        }
    }

    private void assertNoCredentialAccess() {
        assertThat(authorization.getRevokedAt()).isNull();
        verifyNoInteractions(bootstraps, authorizations);
    }

    private void mode(MultiOrgMode mode) {
        when(organizations.enforced()).thenReturn(mode == MultiOrgMode.ON);
        when(organizations.shadow()).thenReturn(mode == MultiOrgMode.SHADOW);
    }

    private int expected(String route) {
        return switch (route) { case "create" -> 201; case "revoke" -> 204; default -> 200; };
    }

    private MockHttpServletRequestBuilder request(String route, UUID organization) {
        cache.invalidateAll();
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, organization == null ? OWN : organization,
                1, Set.of("practical-challenge.git-authorization.read", "practical-challenge.git-authorization.write")));
        String root = "/api/practical-challenge/challenges/" + CHALLENGE + "/git-local/authorizations";
        var request = switch (route) {
            case "create" -> post(root).contentType(MediaType.APPLICATION_JSON).content("{\"device_label\":\"Laptop\"}");
            case "list" -> get(root);
            case "revoke" -> delete(root + "/" + AUTHORIZATION);
            default -> throw new IllegalArgumentException("Unknown route");
        };
        request.header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, USER.toString())
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
        return organization == null ? request : request.header(IdentityHeaders.ORGANIZATION_ID, organization.toString());
    }
}
