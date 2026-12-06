package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService;
import ar.edu.utn.frc.tup.p4.assessment.review.web.MyCodeReviewsController;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringOperationDispatcher;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringOperationService;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringPendingProposalService;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringProposalService;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringSnapshotQueryService;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringWireJson;
import ar.edu.utn.frc.tup.p4.authoring.application.ChangeSetValidator;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService;
import ar.edu.utn.frc.tup.p4.authoring.application.port.out.CourseAuthoringPolicyPort;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringOperationRepository;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringProposalRepository;
import ar.edu.utn.frc.tup.p4.authoring.web.AuthoringCopilotController;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exercises the real auxiliary services and starter through HTTP before any expiry or decision. */
@WebMvcTest({MyCodeReviewsController.class, AuthoringCopilotController.class})
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, OrganizationAccess.class,
        AuthoringOperationService.class, AuthoringProposalService.class, AuthoringPendingProposalService.class,
        AuthoringSnapshotQueryService.class, AuthoringProperties.class, ChangeSetValidator.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class})
class AuxiliaryOrganizationHttpTest {
    private static final UUID USER = UUID.fromString("30000000-0000-4000-8000-000000000001");
    private static final UUID OWN = UUID.fromString("30000000-0000-4000-8000-000000000002");
    private static final UUID FOREIGN = UUID.fromString("30000000-0000-4000-8000-000000000003");
    private static final String ROOT = "/api/practical-challenge";
    private static final String CHALLENGE = "challenge";
    private static final String OPERATION = "operation";
    private static final String PROPOSAL = "proposal";
    private static final String ATTEMPT = "attempt";
    private static final String BASE = "base-revision";
    private static final String IDEMPOTENCY_KEY = "replay-key";
    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuthzProperties authz;

    @Autowired
    private PermissionCache cache;

    @MockitoBean
    private OrganizationProperties organizations;
    @MockitoBean private TeachingMembershipPort teachingMemberships;

    @MockitoBean
    private PermissionSource permissions;

    @MockitoBean
    private AttemptJpaRepository attempts;

    @MockitoBean
    private PracticalChallengeJpaRepository challenges;

    @MockitoBean
    private AuthoringOperationRepository operations;

    @MockitoBean
    private AuthoringProposalRepository proposals;

    @MockitoBean
    private AttemptCodeReviewService reviews;

    @MockitoBean
    private CourseAuthoringPolicyPort coursePolicy;

    @MockitoBean
    private WorkspaceSnapshotService snapshots;

    @MockitoBean
    private AuthoringOperationDispatcher dispatcher;

    @MockitoBean
    private KafkaCorrelationContext correlation;

    @MockitoBean
    private PlatformTransactionManager transactions;

    @MockitoBean
    private EntityManager entityManager;

    private AuthoringProposalEntity proposal;

    @TestConfiguration
    @EnableWebSecurity
    static class Configuration {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @BeforeEach
    void seedsOwnedResources() {
        authz.setMode(AuthzProperties.Mode.ON);
        cache.invalidateAll();
        mode(MultiOrgMode.ON);
        seedResources(NOW.plusSeconds(3600));
    }

    private void seedResources(Instant expiresAt) {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT).studentId(USER.toString()).organizationId(OWN).build()));
        var challenge = PracticalChallengeEntity.builder().id(CHALLENGE).organizationId(OWN)
                .userCreatorId(USER.toString()).courseCohortId("cohort").versionCommitSha(BASE).build();
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(challenges.findByIdForReferenceUpdate(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(teachingMemberships.teachingMembershipOf("cohort", USER.toString())).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership("cohort", USER.toString(),
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        var operation = AuthoringOperationEntity.builder().id(OPERATION).challengeId(CHALLENGE)
                .teacherId(USER.toString()).status(AuthoringOperationStatus.READY).baseRevision(BASE)
                .payloadSha256(AuthoringWireJson.sha256("challenge_id=" + CHALLENGE
                        + "\nbase_revision=" + BASE + "\ninstruction=Improve validation"))
                .snapshot("[]").snapshotSha256("a".repeat(64)).createdAt(NOW).updatedAt(NOW)
                .expiresAt(expiresAt).build();
        when(operations.findById(OPERATION)).thenReturn(Optional.of(operation));
        when(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(USER.toString(), CHALLENGE, IDEMPOTENCY_KEY))
                .thenReturn(Optional.of(operation));
        var changeSet = new ChangeSet(1, "request", "cohort", CHALLENGE, BASE, "a".repeat(64), "Summary",
                List.of(new ChangeSetOperation(ChangeSetOperation.Operation.CREATE, "a.txt", null, "new")));
        proposal = AuthoringProposalEntity.builder().id(PROPOSAL).operationId(OPERATION).challengeId(CHALLENGE)
                .teacherId(USER.toString()).status(AuthoringProposalStatus.PENDING_REVIEW).baseRevision(BASE)
                .changeSet(AuthoringWireJson.changeSetJson(changeSet)).snapshotSha256("a".repeat(64))
                .createdAt(NOW).updatedAt(NOW).expiresAt(expiresAt).build();
        when(proposals.findById(PROPOSAL)).thenReturn(Optional.of(proposal));
        when(proposals.findByIdForUpdate(PROPOSAL)).thenReturn(Optional.of(proposal));
        when(proposals.findFirstByTeacherIdAndChallengeIdAndStatusAndExpiresAtAfterOrderByCreatedAtDescIdDesc(
                USER.toString(), CHALLENGE, AuthoringProposalStatus.PENDING_REVIEW, NOW))
                .thenReturn(Optional.of(proposal));
    }

    static Stream<String> routes() {
        return Stream.of("review", "operation", "snapshot", "proposal", "pending", "accept", "reject", "start");
    }

    @ParameterizedTest
    @MethodSource("routes")
    void ownOrganizationRemainsAccessible(String route) throws Exception {
        mvc.perform(request(route, OWN)).andExpect(status().isOk());
        if ("review".equals(route)) {
            verify(reviews).published(ATTEMPT);
        } else if ("accept".equals(route) || "reject".equals(route)) {
            assertThat(proposal.getStatus()).isEqualTo("accept".equals(route)
                    ? AuthoringProposalStatus.ACCEPTED : AuthoringProposalStatus.REJECTED);
        } else if ("start".equals(route)) {
            verifyNoInteractions(coursePolicy, snapshots, transactions, dispatcher);
        }
    }

    @ParameterizedTest
    @MethodSource("routes")
    void foreignAndMissingResourcesHaveTheSameProblemWithoutMutation(String route) throws Exception {
        String foreign = mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(endsWith("/route-not-found")))
                .andReturn().getResponse().getContentAsString();
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.empty());
        when(operations.findById(OPERATION)).thenReturn(Optional.empty());
        when(proposals.findById(PROPOSAL)).thenReturn(Optional.empty());
        when(proposals.findByIdForUpdate(PROPOSAL)).thenReturn(Optional.empty());
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.empty());
        when(challenges.findByIdForReferenceUpdate(CHALLENGE)).thenReturn(Optional.empty());
        String missing = mvc.perform(request(route, OWN)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(withoutTimestamp(foreign)).isEqualTo(withoutTimestamp(missing));
        assertNoMutationOrContentRead();
    }

    @ParameterizedTest
    @MethodSource("routes")
    void foreignExpiredResourcesAreDeniedBeforeExpiryOrDecision(String route) throws Exception {
        seedResources(NOW.minusSeconds(1));
        mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound());
        assertNoMutationOrContentRead();
    }

    @ParameterizedTest
    @ValueSource(strings = {"operation", "snapshot", "proposal", "pending", "accept", "reject", "start"})
    void missingPersistedParentIsDeniedBeforeExpiryOrDecision(String route) throws Exception {
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.empty());
        when(challenges.findByIdForReferenceUpdate(CHALLENGE)).thenReturn(Optional.empty());
        mvc.perform(request(route, OWN)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(endsWith("/route-not-found")));
        assertNoMutationOrContentRead();
    }

    @ParameterizedTest
    @ValueSource(strings = {"operation", "snapshot", "proposal"})
    void tenantComesFromThePersistedParentNotTheChallengeInTheUrl(String route) throws Exception {
        String persistedParent = "foreign-challenge";
        when(challenges.findById(persistedParent)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(persistedParent).organizationId(FOREIGN).userCreatorId(USER.toString()).build()));
        when(operations.findById(OPERATION)).thenReturn(Optional.of(AuthoringOperationEntity.builder()
                .id(OPERATION).challengeId(persistedParent).teacherId(USER.toString()).build()));
        when(proposals.findById(PROPOSAL)).thenReturn(Optional.of(AuthoringProposalEntity.builder()
                .id(PROPOSAL).challengeId(persistedParent).teacherId(USER.toString()).build()));
        mvc.perform(request(route, OWN)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(endsWith("/route-not-found")));
        assertNoMutationOrContentRead();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void organizationIsRecheckedAfterTheLockedRefreshBeforeReplayOrCreation(boolean replay) throws Exception {
        var operation = operations.findById(OPERATION).orElseThrow();
        when(operations.findByTeacherIdAndChallengeIdAndIdempotencyKey(USER.toString(), CHALLENGE, IDEMPOTENCY_KEY))
                .thenReturn(Optional.empty(), replay ? Optional.of(operation) : Optional.empty());
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        doAnswer(invocation -> {
            PracticalChallengeEntity refreshed = invocation.getArgument(0);
            ReflectionTestUtils.setField(refreshed, "organizationId", FOREIGN);
            return null;
        }).when(entityManager).refresh(any());
        when(snapshots.snapshotFor(any(), anyString())).thenReturn(new WorkspaceSnapshotService.WorkspaceSnapshot(
                BASE, "hash", "[]", List.of()));
        when(correlation.current()).thenReturn(new KafkaCorrelationContext.Correlation("trace", "request"));

        mvc.perform(request("start", OWN)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(endsWith("/route-not-found")));
        verify(coursePolicy).requireAuthoringEnabled("cohort");
        verify(operations, never()).save(any());
        verify(operations, never()).expireActive(anyString(), anyString(), any(), any(), any());
        verify(proposals, never()).expirePending(anyString(), anyString(), any(), any(), any());
        verifyNoInteractions(dispatcher);
        verify(snapshots, never()).snapshotFor(any(), anyString());
    }

    @ParameterizedTest
    @MethodSource("routes")
    void organizationMembershipDoesNotReplaceOwnership(String route) throws Exception {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT).studentId("another-owner").organizationId(OWN).build()));
        var challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE).userCreatorId("another-owner").organizationId(OWN).build();
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(challenges.findByIdForReferenceUpdate(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(operations.findById(OPERATION)).thenReturn(Optional.of(AuthoringOperationEntity.builder()
                .id(OPERATION).challengeId(CHALLENGE).teacherId("another-owner").build()));
        when(proposals.findById(PROPOSAL)).thenReturn(Optional.of(AuthoringProposalEntity.builder()
                .id(PROPOSAL).challengeId(CHALLENGE).teacherId("another-owner").build()));
        for (MultiOrgMode mode : MultiOrgMode.values()) {
            mode(mode);
            mvc.perform(request(route, OWN)).andExpect(status().isNotFound());
        }
        assertNoMutationOrContentRead();
    }

    private void assertNoMutationOrContentRead() {
        assertThat(proposal.getStatus()).isEqualTo(AuthoringProposalStatus.PENDING_REVIEW);
        assertThat(proposal.getDecidedAt()).isNull();
        verify(proposals, never()).save(any());
        verify(proposals, never()).expirePending(anyString(), anyString(), any(), any(), any());
        verify(proposals, never()).expireOneIfPending(anyString(), any(), any(), any());
        verify(operations, never()).expireActive(anyString(), anyString(), any(), any(), any());
        verify(operations, never()).save(any());
        verifyNoInteractions(reviews, snapshots, coursePolicy);
    }

    @ParameterizedTest
    @MethodSource("routes")
    void offAndShadowPreserveLegacyAccess(String route) throws Exception {
        mode(MultiOrgMode.OFF);
        mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound());
        seedsOwnedResources();
        mode(MultiOrgMode.SHADOW);
        mvc.perform(request(route, FOREIGN)).andExpect(status().isNotFound());
    }

    private void mode(MultiOrgMode mode) {
        when(organizations.enforced()).thenReturn(mode == MultiOrgMode.ON);
        when(organizations.shadow()).thenReturn(mode == MultiOrgMode.SHADOW);
    }

    private MockHttpServletRequestBuilder request(String route, UUID organization) {
        cache.invalidateAll();
        when(permissions.load(USER)).thenReturn(new PermissionSnapshot(USER, organization, 1,
                Set.of("practical-challenge.authoring-copilot.read",
                        "practical-challenge.authoring-copilot.write")));
        String root = ROOT + "/challenges/" + CHALLENGE + "/authoring";
        MockHttpServletRequestBuilder request = switch (route) {
            case "review" -> get(ROOT + "/attempts/" + ATTEMPT + "/code-reviews");
            case "operation" -> get(root + "/operations/" + OPERATION);
            case "snapshot" -> get(root + "/operations/" + OPERATION + "/snapshot");
            case "proposal" -> get(root + "/proposals/" + PROPOSAL);
            case "pending" -> get(root + "/proposals/pending");
            case "start" -> post(root + "/operations").header("Idempotency-Key", IDEMPOTENCY_KEY)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"instruction\":\"Improve validation\",\"base_revision\":\"" + BASE + "\"}");
            case "accept", "reject" -> post(root + "/proposals/" + PROPOSAL + "/decision")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"" + route.toUpperCase(Locale.ROOT)
                            + "\",\"accepted_paths\":" + ("accept".equals(route) ? "[\"a.txt\"]" : "[]") + "}");
            default -> throw new IllegalArgumentException("Unknown route");
        };
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER.toString())
                .header(IdentityHeaders.USER_ROLES, "review".equals(route) ? "STUDENT" : "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, organization.toString());
    }

    private static String withoutTimestamp(String problem) {
        return problem.replaceAll("\"timestamp\":\"[^\"]*\"", "\"timestamp\":\"ignored\"");
    }
}
