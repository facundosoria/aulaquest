package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.WorkspaceSnapshot;
import ar.edu.utn.frc.tup.p4.authoring.application.port.out.CourseAuthoringPolicyPort;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringLlmProperties;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringProperties;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.AuthoringLlmClient;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.AuthoringLlmTransientException;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.LlmRequestResponse;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm.LlmStatusResponse;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringOperationRepository;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringProposalRepository;
import ar.edu.utn.frc.tup.p4.config.ServiceClientProperties;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.llm.outbox.KafkaCorrelationContext;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;

import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Real PostgreSQL concurrency of the production services: the challenge row
 * lock serializes both distinct-key starts and the two decisions of a proposal.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false",
        "spring.datasource.driver-class-name=org.postgresql.Driver"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({AuthoringOperationService.class, AuthoringProposalService.class, AuthoringProperties.class,
        ChangeSetValidator.class, ChallengeAccessPolicy.class, RequestTeachingMemberships.class,
        AuthoringServicePostgresTest.TeachingConfig.class, AuthoringServicePostgresTest.ClockConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AuthoringServicePostgresTest {

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final String TEACHER = "00000000-0000-4000-8000-0000000000a1";

    private static final String COHORT = "cohort-pg";

    private static final String BASE = "base-revision-pg";

    private static final String TOKEN_PATH = "/api/users/public/auth/token";

    private static final String SUBMIT_PATH =
            "/api/llm/v1/courses/" + COHORT + "/practical-change-set-requests";

    private static final Set<AuthoringOperationStatus> POLLED = Set.of(
            AuthoringOperationStatus.ACCEPTED,
            AuthoringOperationStatus.GENERATING);

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AuthoringServicePostgresTest.class);

    @RegisterExtension
    static final WireMockExtension LLM = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private AuthoringOperationService operations;

    @Autowired
    private AuthoringProposalService proposals;

    @Autowired
    private AuthoringOperationRepository operationRepository;

    @Autowired
    private AuthoringProposalRepository proposalRepository;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private LanguageJpaRepository languages;

    @Autowired
    private ProfileJpaRepository profiles;

    @Autowired
    private ChallengeTypeJpaRepository types;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MutableClock clock;

    @MockitoBean
    private WorkspaceSnapshotService snapshots;

    @MockitoBean
    private CourseAuthoringPolicyPort coursePolicy;

    @MockitoBean
    private AuthoringOperationDispatcher dispatcher;

    @MockitoBean
    private KafkaCorrelationContext correlation;

    @MockitoBean
    private OrganizationAccess organizationAccess;

    private String challengeId;

    @BeforeEach
    void createsTheChallenge() {
        clock.reset();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        LanguageEntity language = languages.saveAndFlush(LanguageEntity.builder()
                .id("language-" + suffix).name("JAVA-" + suffix).build());
        ProfileEntity profile = profiles.saveAndFlush(ProfileEntity.builder()
                .id("profile-" + suffix).name("profile-" + suffix).language(language).version(1).active(true)
                .build());
        ChallengeTypeEntity type = types.saveAndFlush(ChallengeTypeEntity.builder()
                .id("type-" + suffix).profile(profile).modificationDatetime(Instant.parse("2026-10-22T12:00:00Z"))
                .version(1).active(true).allowMultifile(true).build());
        challengeId = UUID.randomUUID().toString();
        challenges.saveAndFlush(PracticalChallengeEntity.builder()
                .id(challengeId).organizationId(TEST_ORGANIZATION_ID)
                .challengeId(challengeId).challengeType(type).statement("statement")
                .repositoryUrl("org/repository").versionCommitSha(BASE).courseId("course")
                .courseCohortId(COHORT).userCreatorId(TEACHER)
                .creationDatetime(Instant.parse("2026-10-22T12:00:00Z")).version(1)
                .provisioningStatus(ProvisioningStatus.READY).build());
        when(snapshots.snapshotFor(any(PracticalChallengeEntity.class), eq(TEACHER))).thenReturn(snapshot());
        when(correlation.current()).thenReturn(new KafkaCorrelationContext.Correlation(
                "00-00000000000000000000000000000001-0000000000000001-01", "request-pg"));
    }

    @Test
    void concurrentDistinctKeysRespectTheActiveLimit() throws Exception {
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int index = 0; index < 2; index++) {
                String key = "key-" + index;
                executor.execute(() -> {
                    try {
                        start.await(5, TimeUnit.SECONDS);
                        operations.start(new AuthoringStartCommand(challengeId, TEACHER, key, "instruction", null));
                        accepted.incrementAndGet();
                    } catch (AuthoringException conflict) {
                        if (conflict.getCode() == PracticalErrorCode.PRACTICAL_AUTHORING_OPERATION_ACTIVE) {
                            rejected.incrementAndGet();
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            start.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(15, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }
        assertThat(accepted.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(1);
        assertThat(operationRepository.countByTeacherIdAndChallengeIdAndStatusIn(TEACHER, challengeId,
                List.of(ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus.PENDING_DISPATCH)))
                .isEqualTo(1);
    }

    @Test
    void concurrentDecisionsOfOneProposalHaveOneWinner() throws Exception {
        String operationId = operations.start(new AuthoringStartCommand(challengeId, TEACHER, "decision-key",
                "instruction", null)).operation().getId();
        jdbc.update("update authoring_operations set status = 'ACCEPTED', remote_request_id = 'remote-1', "
                + "poll_claim_token = 'test-token', poll_claimed_until = ? where id = ?",
                java.sql.Timestamp.from(clock.instant().plusSeconds(60)), operationId);
        ChangeSet changeSet = new ChangeSet(1, "remote-1", COHORT, challengeId, BASE, "snapshot", "summary",
                List.of(new ChangeSetOperation(ChangeSetOperation.Operation.MODIFY, "a.txt", "before", "after")));
        String proposalId = proposals.publish(operationId, changeSet, "test-token").getId();

        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int index = 0; index < 2; index++) {
                executor.execute(() -> {
                    try {
                        start.await(5, TimeUnit.SECONDS);
                        proposals.decide(new AuthoringDecisionCommand(challengeId, proposalId, TEACHER, "ACCEPT",
                                List.of("a.txt")));
                        accepted.incrementAndGet();
                    } catch (AuthoringException conflict) {
                        rejected.incrementAndGet();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            start.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(15, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }
        assertThat(accepted.get()).isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(1);
        assertThat(proposalRepository.findById(proposalId).orElseThrow().getStatus())
                .isEqualTo(AuthoringProposalStatus.ACCEPTED);
    }

    @Test
    void anExpiredOperationFreesTheActiveSlotAndKeepsTheExpiredStatus() {
        String first = start("ttl-operation-first");
        clock.advance(Duration.ofMinutes(11));

        String second = start("ttl-operation-second");

        assertThat(operationRepository.findById(first).orElseThrow().getStatus())
                .isEqualTo(AuthoringOperationStatus.EXPIRED);
        assertThat(operationRepository.findById(second).orElseThrow().getStatus())
                .isEqualTo(AuthoringOperationStatus.PENDING_DISPATCH);
        assertThat(operationRepository.countByTeacherIdAndChallengeIdAndStatusIn(TEACHER, challengeId,
                List.of(AuthoringOperationStatus.PENDING_DISPATCH, AuthoringOperationStatus.ACCEPTED,
                        AuthoringOperationStatus.GENERATING))).isEqualTo(1);
    }

    @Test
    void anExpiredProposalFreesThePendingSlotAndKeepsTheExpiredStatus() {
        String operationId = start("ttl-proposal-operation");
        String proposalId = proposals.publish(operationId, changeSet(), acceptedAndPolled(operationId)).getId();
        clock.advance(Duration.ofDays(8));

        String next = start("ttl-proposal-next");

        assertThat(proposalRepository.findById(proposalId).orElseThrow().getStatus())
                .isEqualTo(AuthoringProposalStatus.EXPIRED);
        assertThat(proposalRepository.countByTeacherIdAndChallengeIdAndStatus(TEACHER, challengeId,
                AuthoringProposalStatus.PENDING_REVIEW)).isZero();
        assertThat(operationRepository.findById(next).orElseThrow().getStatus())
                .isEqualTo(AuthoringOperationStatus.PENDING_DISPATCH);
    }

    @Test
    void anExpiredClaimCannotPublishAndPersistsTheOperationExpiration() {
        String operationId = start("ttl-publish-operation");
        String pollToken = acceptedAndPolled(operationId);
        clock.advance(Duration.ofMinutes(11));

        assertThatThrownBy(() -> proposals.publish(operationId, changeSet(), pollToken))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.GONE);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_OPERATION_EXPIRED);
                    assertThat(failure.getCode().code()).isEqualTo("authoring_operation_expired");
                });
        assertThat(operationRepository.findById(operationId).orElseThrow().getStatus())
                .isEqualTo(AuthoringOperationStatus.EXPIRED);
        assertThat(proposalRepository.findByOperationId(operationId)).isEmpty();
    }

    @Test
    void anExpiredProposalCannotBeDecidedAndPersistsTheProposalExpiration() {
        String operationId = start("ttl-decide-operation");
        String proposalId = proposals.publish(operationId, changeSet(), acceptedAndPolled(operationId)).getId();
        clock.advance(Duration.ofDays(8));

        assertThatThrownBy(() -> proposals.decide(new AuthoringDecisionCommand(challengeId, proposalId,
                TEACHER, "ACCEPT", List.of("a.txt"))))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.GONE);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_PROPOSAL_EXPIRED);
                    assertThat(failure.getCode().code()).isEqualTo("authoring_proposal_expired");
                });
        assertThat(proposalRepository.findById(proposalId).orElseThrow().getStatus())
                .isEqualTo(AuthoringProposalStatus.EXPIRED);
    }

    @Test
    void aReclaimedPollerCannotPublishNorOverwriteTheFreshStatus() {
        String operationId = start("poll-fencing-operation");
        String staleToken = acceptedAndPolled(operationId);
        clock.advance(Duration.ofSeconds(31));
        Instant now = clock.instant();
        String freshToken = UUID.randomUUID().toString();
        assertThat(operationRepository.claimForPoll(operationId, POLLED, now, now.plusSeconds(30),
                freshToken)).isEqualTo(1);

        assertThatThrownBy(() -> proposals.publish(operationId, changeSet(), staleToken))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE));
        operationRepository.markFailedIfPolled(operationId, staleToken, AuthoringOperationStatus.FAILED,
                "safe_failure", now);
        operationRepository.markExpiredIfPolled(operationId, staleToken, AuthoringOperationStatus.EXPIRED, now);
        assertThat(operationRepository.findById(operationId).orElseThrow().getStatus())
                .isEqualTo(AuthoringOperationStatus.ACCEPTED);

        String proposalId = proposals.publish(operationId, changeSet(), freshToken).getId();
        assertThat(proposals.publish(operationId, changeSet(), freshToken).getId()).isEqualTo(proposalId);
        assertThat(operationRepository.findById(operationId).orElseThrow().getStatus())
                .isEqualTo(AuthoringOperationStatus.READY);
        assertThat(proposalRepository.countByTeacherIdAndChallengeIdAndStatus(TEACHER, challengeId,
                AuthoringProposalStatus.PENDING_REVIEW)).isEqualTo(1);
    }

    @Test
    void anUnreclaimedExpiredPollLeaseCannotPublishOrTransition() {
        String operationId = start("poll-lease-expiry-operation");
        String staleToken = acceptedAndPolled(operationId);
        clock.advance(Duration.ofSeconds(31));
        Instant now = clock.instant();

        assertThatThrownBy(() -> proposals.publish(operationId, changeSet(), staleToken))
                .isInstanceOfSatisfying(AuthoringException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(failure.getCode())
                            .isEqualTo(PracticalErrorCode.PRACTICAL_AUTHORING_PROVIDER_UNAVAILABLE);
                });
        assertThat(operationRepository.findById(operationId).orElseThrow().getStatus())
                .isEqualTo(AuthoringOperationStatus.ACCEPTED);
        assertThat(operationRepository.findById(operationId).orElseThrow().getPollClaimToken())
                .isEqualTo(staleToken);
        assertThat(proposalRepository.findByOperationId(operationId)).isEmpty();

        assertThat(operationRepository.schedulePollIfPolled(operationId, staleToken, now.plusSeconds(3), now))
                .isZero();
        assertThat(operationRepository.markGeneratingIfPolled(operationId, staleToken,
                AuthoringOperationStatus.GENERATING, now.plusSeconds(3), now)).isZero();
        assertThat(operationRepository.markFailedIfPolled(operationId, staleToken,
                AuthoringOperationStatus.FAILED, "safe_failure", now)).isZero();
        assertThat(operationRepository.markExpiredIfPolled(operationId, staleToken,
                AuthoringOperationStatus.EXPIRED, now)).isZero();

        AuthoringOperationEntity unchanged = operationRepository.findById(operationId).orElseThrow();
        assertThat(unchanged.getStatus()).isEqualTo(AuthoringOperationStatus.ACCEPTED);
        assertThat(unchanged.getPollClaimToken()).isEqualTo(staleToken);
        assertThat(unchanged.getPollClaimedUntil()).isEqualTo(now.minusSeconds(1));
        assertThat(proposalRepository.findByOperationId(operationId)).isEmpty();

        String freshToken = UUID.randomUUID().toString();
        assertThat(operationRepository.claimForPoll(operationId, POLLED, now, now.plusSeconds(30), freshToken))
                .isEqualTo(1);
        String proposalId = proposals.publish(operationId, changeSet(), freshToken).getId();
        assertThat(proposals.publish(operationId, changeSet(), freshToken).getId()).isEqualTo(proposalId);
        assertThat(operationRepository.findById(operationId).orElseThrow().getStatus())
                .isEqualTo(AuthoringOperationStatus.READY);
        assertThat(proposalRepository.countByTeacherIdAndChallengeIdAndStatus(TEACHER, challengeId,
                AuthoringProposalStatus.PENDING_REVIEW)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GENERATING", "FAILED"})
    void aSlowRemoteAnswerCannotTransitionAfterThePollLeaseExpired(String remoteStatus) {
        String operationId = start("slow-poll-" + remoteStatus);
        acceptedForPoll(operationId);
        AuthoringLlmClient client = mock(AuthoringLlmClient.class);
        when(client.status(any())).thenAnswer(invocation -> {
            clock.advance(Duration.ofSeconds(31));
            return new LlmStatusResponse("remote-1", remoteStatus,
                    "FAILED".equals(remoteStatus) ? "safe_failure" : null);
        });

        AuthoringOperationDispatcher poller = dispatcher(client);
        try {
            poller.pollOperation(operationId);
        } finally {
            poller.shutdown();
        }

        AuthoringOperationEntity operation = operationRepository.findById(operationId).orElseThrow();
        assertThat(operation.getStatus()).isEqualTo(AuthoringOperationStatus.ACCEPTED);
        assertThat(operation.getPollClaimToken()).isNotNull();
        assertThat(operation.getPollClaimedUntil()).isEqualTo(clock.instant().minusSeconds(1));
        assertThat(proposalRepository.findByOperationId(operationId)).isEmpty();
    }

    @Test
    void aSlowTransientFailureCannotRescheduleAfterThePollLeaseExpired() {
        String operationId = start("slow-transient-poll");
        acceptedForPoll(operationId);
        AuthoringLlmClient client = mock(AuthoringLlmClient.class);
        when(client.status(any())).thenAnswer(invocation -> {
            clock.advance(Duration.ofSeconds(31));
            throw new AuthoringLlmTransientException("timeout", null);
        });

        AuthoringOperationDispatcher poller = dispatcher(client);
        try {
            poller.pollOperation(operationId);
        } finally {
            poller.shutdown();
        }

        AuthoringOperationEntity operation = operationRepository.findById(operationId).orElseThrow();
        assertThat(operation.getStatus()).isEqualTo(AuthoringOperationStatus.ACCEPTED);
        assertThat(operation.getPollClaimToken()).isNotNull();
        assertThat(operation.getPollClaimedUntil()).isEqualTo(clock.instant().minusSeconds(1));
        assertThat(operation.getNextPollAt()).isEqualTo(clock.instant().minusSeconds(1));
        assertThat(proposalRepository.findByOperationId(operationId)).isEmpty();
    }

    @Test
    void aSlowDispatchAcceptanceCannotTransitionAfterTheDispatchLeaseExpired() {
        String operationId = start("slow-dispatch-accept");
        AuthoringLlmClient client = mock(AuthoringLlmClient.class);
        when(client.submit(any())).thenAnswer(invocation -> {
            clock.advance(Duration.ofSeconds(31));
            return new LlmRequestResponse("remote-late", null, "PENDING", clock.instant().toString());
        });

        AuthoringOperationDispatcher late = dispatcher(client);
        try {
            late.dispatchOperation(operationId);
        } finally {
            late.shutdown();
        }

        AuthoringOperationEntity operation = operationRepository.findById(operationId).orElseThrow();
        assertThat(operation.getStatus()).isEqualTo(AuthoringOperationStatus.PENDING_DISPATCH);
        assertThat(operation.getRemoteRequestId()).isNull();
        assertThat(operation.getDispatchClaimToken()).isNotNull();
        assertThat(operation.getDispatchClaimedUntil()).isEqualTo(clock.instant().minusSeconds(1));
    }

    @Test
    void aLivePollLeaseStillReconcilesTheRemoteGeneratingStatus() {
        String operationId = start("live-poll-generating");
        acceptedForPoll(operationId);
        AuthoringLlmClient client = mock(AuthoringLlmClient.class);
        when(client.status(any())).thenReturn(new LlmStatusResponse("remote-1", "GENERATING", null));

        AuthoringOperationDispatcher poller = dispatcher(client);
        try {
            poller.pollOperation(operationId);
        } finally {
            poller.shutdown();
        }

        AuthoringOperationEntity operation = operationRepository.findById(operationId).orElseThrow();
        assertThat(operation.getStatus()).isEqualTo(AuthoringOperationStatus.GENERATING);
        assertThat(operation.getPollClaimToken()).isNull();
        assertThat(operation.getNextPollAt()).isEqualTo(clock.instant().plusSeconds(3));
        assertThat(proposalRepository.findByOperationId(operationId)).isEmpty();
    }

    @Test
    void aRestartedDispatcherProcessesTheDurableRowWithoutDuplicatingTheRequest() {
        String key = "restart-" + UUID.randomUUID();
        AuthoringOperationDispatcher closedBeforeDispatch = dispatcher();
        closedBeforeDispatch.shutdown();
        String operationId = start(key);
        LLM.stubFor(post(urlEqualTo(TOKEN_PATH))
                .willReturn(okJson("{\"access_token\":\"restart-token\",\"expires_in\":300}")));
        LLM.stubFor(post(urlEqualTo(SUBMIT_PATH + "?organization_id=" + TEST_ORGANIZATION_ID)).willReturn(aResponse().withStatus(202)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"remote-restart\",\"status\":\"PENDING\"}")));
        LLM.verify(0, postRequestedFor(urlEqualTo(SUBMIT_PATH + "?organization_id=" + TEST_ORGANIZATION_ID)));

        AuthoringOperationDispatcher restarted = dispatcher();
        try {
            restarted.dispatchPending();
        } finally {
            restarted.shutdown();
        }
        AuthoringOperationEntity accepted = operationRepository.findById(operationId).orElseThrow();
        assertThat(accepted.getId()).isEqualTo(operationId);
        assertThat(accepted.getStatus()).isEqualTo(AuthoringOperationStatus.ACCEPTED);
        assertThat(accepted.getRemoteRequestId()).isEqualTo("remote-restart");

        AuthoringOperationDispatcher secondRestart = dispatcher();
        try {
            secondRestart.dispatchPending();
        } finally {
            secondRestart.shutdown();
        }

        LLM.verify(1, postRequestedFor(urlEqualTo(SUBMIT_PATH + "?organization_id=" + TEST_ORGANIZATION_ID)).withHeader("Idempotency-Key", equalTo(key)));
        AuthoringOperationEntity unchanged = operationRepository.findById(operationId).orElseThrow();
        assertThat(unchanged.getId()).isEqualTo(operationId);
        assertThat(unchanged.getStatus()).isEqualTo(AuthoringOperationStatus.ACCEPTED);
        assertThat(unchanged.getRemoteRequestId()).isEqualTo("remote-restart");
        assertThat(proposalRepository.findByOperationId(operationId)).isEmpty();
    }

    private String start(String idempotencyKey) {
        return operations.start(new AuthoringStartCommand(challengeId, TEACHER, idempotencyKey, "instruction", null))
                .operation().getId();
    }

    private String acceptedAndPolled(String operationId) {
        Instant now = clock.instant();
        String dispatchToken = UUID.randomUUID().toString();
        assertThat(operationRepository.claimForDispatch(operationId, AuthoringOperationStatus.PENDING_DISPATCH,
                now, now.plusSeconds(30), dispatchToken)).isEqualTo(1);
        operationRepository.markAcceptedFenced(operationId, dispatchToken, "remote-1", now, now);
        String pollToken = UUID.randomUUID().toString();
        assertThat(operationRepository.claimForPoll(operationId, POLLED, now, now.plusSeconds(30), pollToken))
                .isEqualTo(1);
        return pollToken;
    }

    private ChangeSet changeSet() {
        return new ChangeSet(1, "remote-1", COHORT, challengeId, BASE, "snapshot", "summary",
                List.of(new ChangeSetOperation(ChangeSetOperation.Operation.MODIFY, "a.txt", "before", "after")));
    }

    private AuthoringOperationDispatcher dispatcher() {
        RestClient gateway = RestClient.builder().baseUrl(LLM.baseUrl()).build();
        ServiceTokenClient tokens = new ServiceTokenClient(
                (audience, scopes, actor, organizationId) -> "test-service-token");
        return dispatcher(new AuthoringLlmClient(gateway, tokens, new AuthoringLlmProperties(),
                new PersistedOrganizationLookup(jdbc)));
    }

    private AuthoringOperationDispatcher dispatcher(AuthoringLlmClient client) {
        AuthoringLlmProperties llmProperties = new AuthoringLlmProperties();
        llmProperties.setDispatchEnabled(true);
        return new AuthoringOperationDispatcher(operationRepository, proposals, client,
                new ChangeSetValidator(new AuthoringProperties()), clock, llmProperties);
    }

    private void acceptedForPoll(String operationId) {
        Instant now = clock.instant();
        String dispatchToken = UUID.randomUUID().toString();
        assertThat(operationRepository.claimForDispatch(operationId, AuthoringOperationStatus.PENDING_DISPATCH,
                now, now.plusSeconds(30), dispatchToken)).isEqualTo(1);
        operationRepository.markAcceptedFenced(operationId, dispatchToken, "remote-1", now, now);
    }

    private static WorkspaceSnapshot snapshot() {
        return new WorkspaceSnapshot(BASE, "snapshot", "[{\"path\":\"a.txt\",\"content\":\"old\","
                + "\"sha256\":\"before\"}]", List.of(new SnapshotFile("a.txt", "old", "before")));
    }

    /**
     * Clock of the concurrency and TTL scenarios.
     */
    @TestConfiguration
    static class ClockConfig {

        /**
         * Creates the movable clock.
         * @return the clock
         */
        @Bean
        MutableClock authoringClock() {
            return new MutableClock();
        }
    }

    /**
     * Clock the test moves to reach the operation and proposal TTLs.
     */
    static final class MutableClock extends Clock {

        /** First instant of every scenario. */
        private static final Instant START = Instant.parse("2026-10-22T12:00:00Z");

        /** Current scenario instant. */
        private Instant now = START;

        /**
         * Moves the clock forward.
         * @param duration time to add
         */
        void advance(Duration duration) {
            now = now.plus(duration);
        }

        /** Restores the first instant. */
        void reset() {
            now = START;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }


    /**
     * Confirms the teacher of the scenario as a professor of the cohort, through the course source port.
     */
    @TestConfiguration
    static class TeachingConfig {

        @Bean
        TeachingMembershipPort teachingMembershipPort() {
            TeachingMembershipPort port = mock(TeachingMembershipPort.class);
            when(port.teachingMembershipOf(anyString(), eq(TEACHER)))
                    .thenReturn(Optional.of(new TeachingMembership(COHORT, TEACHER, TeachingRole.PROFESSOR)));
            return port;
        }
    }

}
