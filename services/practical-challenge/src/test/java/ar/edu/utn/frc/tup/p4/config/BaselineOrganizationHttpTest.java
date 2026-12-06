package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewService;
import ar.edu.utn.frc.tup.p4.bugfix.application.DraftGradingValidator;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineRepository;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewRepository;
import ar.edu.utn.frc.tup.p4.bugfix.web.BugFixBaselineController;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringAnalyzer;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewService;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringPreviewEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringPreviewRepository;
import ar.edu.utn.frc.tup.p4.refactoring.web.RefactoringBaselineController;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real authoring services and permission starter must check the persisted parent before any effect. */
@WebMvcTest({BugFixBaselineController.class, RefactoringBaselineController.class})
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, OrganizationAccess.class,
        BugFixBaselineService.class, BugFixPreviewService.class,
        RefactoringBaselineService.class, RefactoringPreviewService.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
class BaselineOrganizationHttpTest {
    private static final UUID USER = UUID.fromString("31000000-0000-4000-8000-000000000001");
    private static final UUID OWN = UUID.fromString("31000000-0000-4000-8000-000000000002");
    private static final UUID FOREIGN = UUID.fromString("31000000-0000-4000-8000-000000000003");
    private static final UUID PREVIEW = UUID.fromString("31000000-0000-4000-8000-000000000004");
    private static final String ROOT = "/api/practical-challenge/challenges/challenge/";
    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    @Autowired private MockMvc mvc;
    @Autowired private AuthzProperties authz;
    @Autowired private PermissionCache cache;
    @MockitoBean private OrganizationProperties organizations;
    @MockitoBean private TeachingMembershipPort teachingMemberships;
    @MockitoBean private PermissionSource permissions;
    @MockitoBean private PracticalChallengeJpaRepository challenges;
    @MockitoBean private BugFixBaselineRepository bugBaselines;
    @MockitoBean private BugFixPreviewRepository bugPreviews;
    @MockitoBean private RefactoringBaselineRepository refBaselines;
    @MockitoBean private RefactoringPreviewRepository refPreviews;
    @MockitoBean private WorkspaceService workspace;
    @MockitoBean private RefactoringAnalyzer analyzer;
    @MockitoBean private DraftGradingValidator grading;
    @MockitoBean private PlatformTransactionManager transactions;
    @MockitoBean private TaskScheduler scheduler;

    @TestConfiguration
    @EnableWebSecurity
    static class Configuration {
        @Bean Clock clock() { return Clock.fixed(NOW, ZoneOffset.UTC); }
        @Bean ObjectMapper retainedFilesMapper() { return new ObjectMapper(); }
    }

    @BeforeEach
    void setup() {
        when(organizations.enforced()).thenReturn(true);
        when(bugBaselines.findFirstByChallengeIdOrderByRequestedAtDesc("challenge"))
                .thenReturn(Optional.of(BugFixBaselineEntity.pending("challenge", "source", "tests", NOW)));
        when(refBaselines.findFirstByChallengeIdOrderByRequestedAtDesc("challenge"))
                .thenReturn(Optional.of(RefactoringBaselineEntity.pending("challenge", "source", "tests", NOW)));
        when(bugPreviews.findByIdAndChallengeId(PREVIEW, "challenge")).thenReturn(Optional.of(
                BugFixPreviewEntity.pending(BugFixPreviewRun.builder().previewId(PREVIEW.toString())
                        .challengeId("challenge").language(ProgrammingLanguage.JAVA).build(), "[]", NOW)));
        when(refPreviews.findByIdAndChallengeId(PREVIEW, "challenge")).thenReturn(Optional.of(
                RefactoringPreviewEntity.pending(RefactoringPreviewRun.builder().challengeId("challenge").language(ProgrammingLanguage.JAVA).build(), "[]", null, null, NOW)));
    }

    static Stream<String> routes() {
        return Stream.of("bug-latest", "bug-rerun", "bug-preview", "bug-status",
                "ref-latest", "ref-rerun", "ref-preview", "ref-status");
    }

    static Stream<String> reads() {
        return Stream.of("bug-latest", "bug-status", "ref-latest", "ref-status");
    }

    @ParameterizedTest
    @MethodSource("routes")
    void foreignAndMissingParentsAreIndistinguishableBeforeAnyReadOrMutation(String route) throws Exception {
        for (AuthzProperties.Mode mode : AuthzProperties.Mode.values()) {
            authz.setMode(mode);
            seed(route);
            String foreign = mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString();
            when(challenges.findById("challenge")).thenReturn(Optional.empty());
            when(challenges.findByIdWithType("challenge")).thenReturn(Optional.empty());
            String missing = mvc.perform(request(route, OWN)).andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString();
            assertThat(withoutTimestamp(foreign)).isEqualTo(withoutTimestamp(missing));
        }
        verifyNoInteractions(bugBaselines, bugPreviews, refBaselines, refPreviews, workspace, analyzer, grading);
    }

    @ParameterizedTest
    @MethodSource("reads")
    void ownOrganizationAndLegacyModesRetainAuthorizedReads(String route) throws Exception {
        for (AuthzProperties.Mode mode : AuthzProperties.Mode.values()) {
            authz.setMode(mode);
            seed(route);
            mvc.perform(request(route, OWN)).andExpect(status().isOk());
            when(organizations.enforced()).thenReturn(false);
            when(organizations.shadow()).thenReturn(false);
            mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound());
            when(organizations.shadow()).thenReturn(true);
            mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound());
            when(organizations.enforced()).thenReturn(true);
            when(organizations.shadow()).thenReturn(false);
        }
    }

    private void seed(String route) {
        var challenge = PracticalChallengeEntity.builder().id("challenge").organizationId(OWN)
                .userCreatorId(USER.toString()).repositoryUrl("https://github.com/example/template")
                .challengeType(ChallengeTypeEntity.builder().id(route.startsWith("ref") ? "java-refactoring-v1" : "java-bug-fixing-v1").build())
                .build();
        when(challenges.findById("challenge")).thenReturn(Optional.of(challenge));
        when(challenges.findByIdWithType("challenge")).thenReturn(Optional.of(challenge));
    }

    private MockHttpServletRequestBuilder request(String route, UUID organization) {
        cache.invalidateAll();
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, organization, 1, Set.of(
                "practical-challenge.bugfix-baseline.read", "practical-challenge.bugfix-baseline.write",
                "practical-challenge.refactoring-baseline.read", "practical-challenge.refactoring-baseline.write")));
        MockHttpServletRequestBuilder request = switch (route) {
            case "bug-latest" -> get(ROOT + "bug-fix-baseline");
            case "ref-latest" -> get(ROOT + "refactoring-baseline");
            case "bug-rerun" -> post(ROOT + "bug-fix-baseline/runs");
            case "ref-rerun" -> post(ROOT + "refactoring-baseline/runs");
            case "bug-status" -> get(ROOT + "bug-fix-baseline/previews/" + PREVIEW);
            case "ref-status" -> get(ROOT + "refactoring-baseline/previews/" + PREVIEW);
            case "bug-preview" -> post(ROOT + "bug-fix-baseline/previews").content(files());
            case "ref-preview" -> post(ROOT + "refactoring-baseline/previews").content(files());
            default -> throw new IllegalArgumentException(route);
        };
        return request.contentType(MediaType.APPLICATION_JSON).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER.toString()).header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, organization.toString());
    }

    private static String files() {
        return "{\"files\":[{\"path\":\"src/Main.java\",\"content\":\"class Main {}\"}]}";
    }

    private static String withoutTimestamp(String problem) {
        return problem.replaceAll("\"timestamp\":\"[^\"]*\"", "\"timestamp\":\"ignored\"");
    }
}
