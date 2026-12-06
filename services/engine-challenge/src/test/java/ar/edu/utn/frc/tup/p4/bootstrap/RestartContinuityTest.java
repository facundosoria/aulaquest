package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStartRequest;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningService;
import ar.edu.utn.frc.tup.p4.attempts.worker.AttemptExpirationWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalAttemptRecoveryWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.TheoreticalAttemptRecoveryWorker;
import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

/** Verifies persisted attempt continuation after restarting the complete new composition. */
class RestartContinuityTest {
    private static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NODE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID RESERVED_ITEM_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 20, 12, 0);

    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(RestartContinuityTest.class);

    @Test
    void resumesProvisioningAttemptAfterSelectedCompositionRestart() {
        EmbeddedKafkaKraftBroker kafka = new EmbeddedKafkaKraftBroker(
                1, 1, "challenges.events", "accounting.events");
        kafka.afterPropertiesSet();
        try {
            UUID challengeId = UUID.randomUUID();
            UUID challengeVersionId;
            AttemptEntity pending;
            String rewardSnapshot;

            try (ConfigurableApplicationContext initial = startNewRuntime(kafka.getBrokersAsString(), true)) {
                assertCompleteComposition(initial);
                challengeVersionId = createPracticalChallenge(initial, challengeId).getId();
                initial.getBean(PracticalContentReceiptRepository.class).saveAndFlush(
                        new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), CREATED_AT));

                AttemptOpeningService openingService = initial.getBean(AttemptOpeningService.class);
                assertThatThrownBy(() -> openingService.start(STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, challengeId,
                        new AttemptStartRequest(COURSE_ID, NODE_ID, AttemptType.NORMAL)))
                        .isInstanceOf(ResponseStatusException.class);

                pending = initial.getBean(AttemptRepository.class)
                        .findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                                TestOrganizations.TEST_ORGANIZATION,
                                STUDENT_ID, challengeId, COURSE_ID, AttemptStatus.PROVISIONING)
                        .orElseThrow();
                rewardSnapshot = pending.getRewardParametersSnapshot();
                assertThat(pending.getStartedAt()).isNull();
                assertThat(initial.getBean(RestartableOpeningOperations.class)
                        .remoteCallTransactionStates()).containsExactly(false, false);
            }

            try (ConfigurableApplicationContext restarted = startNewRuntime(kafka.getBrokersAsString(), false)) {
                assertCompleteComposition(restarted);
                AttemptOpeningService openingService = restarted.getBean(AttemptOpeningService.class);
                var resumed = openingService.start(STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, challengeId,
                        new AttemptStartRequest(COURSE_ID, UUID.randomUUID(), AttemptType.LLM));

                assertThat(resumed.attemptId()).isEqualTo(pending.getId());
                assertThat(resumed.challengeVersionId()).isEqualTo(challengeVersionId);
                assertThat(resumed.courseId()).isEqualTo(COURSE_ID);
                assertThat(resumed.status()).isEqualTo(AttemptStatus.STARTED);

                AttemptEntity persisted = restarted.getBean(AttemptRepository.class).findById(pending.getId())
                        .orElseThrow();
                assertThat(persisted.getStatus()).isEqualTo(AttemptStatus.STARTED);
                assertThat(persisted.getChallengeVersionId()).isEqualTo(challengeVersionId);
                assertThat(persisted.getNodeId()).isEqualTo(NODE_ID);
                assertThat(persisted.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
                assertThat(persisted.getUsedItems()).isEqualTo(RESERVED_ITEM_ID.toString());
                assertThat(persisted.getRewardParametersSnapshot()).isEqualTo(rewardSnapshot);
                assertThat(persisted.getStartedAt()).isNotNull();

                RestartableOpeningOperations operations = restarted.getBean(RestartableOpeningOperations.class);
                AttemptProvisioningContext expected = new AttemptProvisioningContext(
                        pending.getId(), TestOrganizations.TEST_ORGANIZATION, challengeId, STUDENT_ID, COURSE_ID,
                        ChallengeCategory.NORMAL, ChallengeType.PRACTICAL, false, null,
                        ItemReservationPolicy.unrestricted(), TimeLimitAction.MARK_LATE, false, false,
                GradingMode.AUTOMATIC, null, null, null, AiPolicy.NONE, AttemptMode.PRACTICE);
                assertThat(operations.reservations()).containsExactly(expected);
                assertThat(operations.provisions()).containsExactly(expected);
                assertThat(operations.remoteCallTransactionStates()).containsExactly(false, false);
            }
        } finally {
            kafka.destroy();
        }
    }

    private ChallengeVersionEntity createPracticalChallenge(
            ConfigurableApplicationContext context, UUID challengeId) {
        context.getBean(ChallengeRepository.class).saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(STUDENT_ID)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdBy(STUDENT_ID)
                .createdAt(CREATED_AT)
                .build());
        return context.getBean(ChallengeVersionRepository.class).saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Restart continuity")
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(true)
                .retries(2)
                .approvalThreshold(60)
                .llmAllowed(false)
                .createdBy(STUDENT_ID)
                .createdAt(CREATED_AT)
                .build());
    }

    private ConfigurableApplicationContext startNewRuntime(String kafkaBootstrapServers, boolean failReservation) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("spring.datasource.url", DATABASE.getJdbcUrl());
        properties.put("spring.datasource.username", DATABASE.getUsername());
        properties.put("spring.datasource.password", DATABASE.getPassword());
        properties.put("spring.datasource.driver-class-name", "org.postgresql.Driver");
        properties.put("spring.jpa.database-platform", "org.hibernate.dialect.PostgreSQLDialect");
        properties.put("spring.jpa.hibernate.ddl-auto", "validate");
        properties.put("spring.jpa.show-sql", "false");
        properties.put("spring.flyway.enabled", "true");
        properties.put("spring.kafka.bootstrap-servers", kafkaBootstrapServers);
        properties.put("spring.kafka.listener.auto-startup", "true");
        properties.put("spring.kafka.consumer.auto-offset-reset", "earliest");
        properties.put("app.kafka.consumer.practical-group-id", "restart-continuity-" + UUID.randomUUID());
        properties.put("app.kafka.consumer.accounting-group-id", "restart-continuity-" + UUID.randomUUID());
        properties.put("app.outbox.publisher-enabled", "true");
        properties.put("app.outbox.publish-interval-ms", "3600000");
        properties.put("app.correction.expiration-enabled", "true");
        properties.put("app.practical-challenge.reconciliation.enabled", "true");
        properties.put("app.theoretical-challenge.reconciliation.enabled", "true");
        properties.put("app.practical-challenge.reconciliation.initial-delay-ms", "3600000");
        properties.put("app.theoretical-challenge.reconciliation.initial-delay-ms", "3600000");
        properties.put("app.practical-challenge.reconciliation.interval-ms", "3600000");
        properties.put("app.theoretical-challenge.reconciliation.interval-ms", "3600000");
        properties.put("app.jwks-url", "http://127.0.0.1:1/.well-known/jwks.json");
        properties.put("app.jwks-refresh-ms", "3600000");
        properties.put("eureka.client.enabled", "false");
        properties.put("server.port", "0");
        properties.put("test.opening.fail-reservation", Boolean.toString(failReservation));

        return new SpringApplicationBuilder(EngineTestConfiguration.class, RestartTestDoubles.class)
                .profiles("prod")
                .web(WebApplicationType.SERVLET)
                .initializers(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("restart-test-properties", properties)))
                .run();
    }

    private void assertCompleteComposition(ConfigurableApplicationContext context) {
        assertThat(context.getBean(ChallengeEventListener.class)).isNotNull();
        assertThat(context.getBean(AttemptExpirationWorker.class)).isNotNull();
        assertThat(context.getBean(PracticalAttemptRecoveryWorker.class)).isNotNull();
        assertThat(context.getBean(TheoreticalAttemptRecoveryWorker.class)).isNotNull();
        assertThat(context.getBean(OutboxPublisher.class)).isNotNull();
        assertThat(context.getBean(KafkaListenerEndpointRegistry.class).getListenerContainers())
                .hasSize(2)
                .allSatisfy(this::assertListenerRunning);
    }

    private void assertListenerRunning(MessageListenerContainer container) {
        assertThat(container.isRunning()).isTrue();
    }

    @Configuration(proxyBeanMethods = false)
    static class RestartTestDoubles {
        @Bean
        @Primary
        CourseAccessClient courseGitAccess() {
            CourseAccessClient client = mock(CourseAccessClient.class);
            when(client.hasGitOrganization(any(), any())).thenReturn(true);
            return client;
        }

        @Bean
        @Primary
        CourseParametersProvider testCourseParametersProvider() {
            CourseParametersProvider provider = mock(CourseParametersProvider.class);
            when(provider.forCourse(any(UUID.class), any())).thenReturn(new CourseParameters(
                    Map.of("easy", 100, "medium", 250, "hard", 500),
                    Map.of("low", 10, "medium", 20, "high", 30), 15, 20, 3, Map.of("mandatory", 100, "optional", 50),
                    Map.of("PAR-01", 2, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1), 0L, null, null));
            return provider;
        }

        @Bean
        @Primary
        RestartableOpeningOperations testOpeningOperations(
                @Value("${test.opening.fail-reservation:true}") boolean failReservation) {
            return new RestartableOpeningOperations(failReservation);
        }
    }

    static final class RestartableOpeningOperations implements AttemptOpeningOperations {
        private final boolean failReservation;
        private final List<AttemptProvisioningContext> reservations = new ArrayList<>();
        private final List<AttemptProvisioningContext> provisions = new ArrayList<>();
        private final List<Boolean> remoteCallTransactionStates = new ArrayList<>();

        RestartableOpeningOperations(boolean shouldFailReservation) {
            failReservation = shouldFailReservation;
        }

        @Override
        public AttemptEligibility checkEligibility(UUID studentId, UUID courseId, UUID nodeId) {
            recordRemoteCall();
            return new AttemptEligibility(true, null);
        }

        @Override
        public AttemptEligibility previewEligibility(UUID studentId, UUID courseId, UUID nodeId) {
            return checkEligibility(studentId, courseId, nodeId);
        }

        @Override
        public AttemptAvailabilityWindow availabilityWindow(UUID courseId, UUID challengeId, UUID nodeId) {
            return AttemptAvailabilityWindow.UNRESTRICTED;
        }

        @Override
        public void requireStudentGitEligibility(UUID studentId, UUID courseId, UUID challengeId,
                UUID organizationId) {
            // The simulated workspace student has a valid Git identity.
        }

        @Override
        public boolean theoreticalContentExists(UUID challengeId, UUID organizationId) {
            return false;
        }

        @Override
        public ReservationOutcome reserve(AttemptProvisioningContext context) {
            recordRemoteCall();
            reservations.add(context);
            if (failReservation) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Simulated reservation failure");
            }
            return new ReservationOutcome(null, List.of(new ReservedItem(RESERVED_ITEM_ID, null)));
        }

        @Override
        public void provision(AttemptProvisioningContext context) {
            recordRemoteCall();
            provisions.add(context);
        }

        @Override
        public PracticalWorkspaceStatus provisionPracticalAsync(AttemptProvisioningContext context) {
            provision(context);
            return new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null);
        }

        @Override
        public PracticalWorkspaceStatus practicalProvisioningStatus(AttemptProvisioningContext context) {
            return new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.PROVISIONING, null);
        }

        List<AttemptProvisioningContext> reservations() {
            return List.copyOf(reservations);
        }

        List<AttemptProvisioningContext> provisions() {
            return List.copyOf(provisions);
        }

        List<Boolean> remoteCallTransactionStates() {
            return List.copyOf(remoteCallTransactionStates);
        }

        private void recordRemoteCall() {
            remoteCallTransactionStates.add(TransactionSynchronizationManager.isActualTransactionActive());
        }
    }
}
