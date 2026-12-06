package com.utn.tpi.roadmap.services.chest;

import com.utn.tpi.roadmap.clients.accounting.ChestRewardClient;
import com.utn.tpi.roadmap.clients.accounting.InMemoryChestRewardClient;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.ChestAttemptState;
import com.utn.tpi.roadmap.models.ChestRewardStatus;
import com.utn.tpi.roadmap.repositories.ChestAttemptRepository;
import com.utn.tpi.roadmap.repositories.ChestConfigRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.ChestConfigFixtures.enabledConfig;
import static org.assertj.core.api.Assertions.assertThat;

/** Reintentos de premios sin confirmar: corre sin pedido y con la organización de cada fila. */
@SpringBootTest
class ChestRewardRetryJobTest {

    private static final UUID OTHER_ORGANIZATION = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

    private static final Duration MIN_AGE = Duration.ofMinutes(1);

    @Autowired
    private ChestAttemptRepository attempts;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private ChestConfigRepository configs;

    @Autowired
    private ChestAttemptStore store;

    @Autowired
    private ChestRewardSettlement settlement;

    @Autowired
    private ChestRewardClient rewardClient;

    @Autowired
    private JdbcTemplate jdbc;

    private InMemoryChestRewardClient rewards;

    private ChestRewardRetryJob job;

    @BeforeEach
    void setUp() {
        rewards = (InMemoryChestRewardClient) rewardClient;
        rewards.reset();
        jdbc.update("DELETE FROM chest_attempt");
        ChestGameProperties properties = new ChestGameProperties(
                new ChestGameProperties.Retry(MIN_AGE, 1));
        job = new ChestRewardRetryJob(store, settlement, properties, jdbc, Clock.systemUTC());
    }

    @AfterEach
    void tearDown() {
        rewards.reset();
    }

    @Test
    @DisplayName("confirma un premio pendiente con el mismo intento y la organización guardada")
    void confirmsAPendingReward() {
        UUID attempt = won(TestOrganization.ID, Duration.ofMinutes(5));

        job.retryPending();

        assertThat(rewardStatusOf(TestOrganization.ID, attempt)).isEqualTo(ChestRewardStatus.CONFIRMED);
        assertThat(rewards.calls()).singleElement().satisfies(credit -> {
            assertThat(credit.attemptId()).isEqualTo(attempt);
            assertThat(credit.organizationId()).isEqualTo(TestOrganization.ID);
        });
    }

    @Test
    @DisplayName("recorre cada organización con su propio contexto")
    void coversEveryOrganization() {
        UUID ours = won(TestOrganization.ID, Duration.ofMinutes(5));
        UUID theirs = won(OTHER_ORGANIZATION, Duration.ofMinutes(5));

        job.retryPending();

        assertThat(rewardStatusOf(TestOrganization.ID, ours)).isEqualTo(ChestRewardStatus.CONFIRMED);
        assertThat(rewardStatusOf(OTHER_ORGANIZATION, theirs)).isEqualTo(ChestRewardStatus.CONFIRMED);
    }

    @Test
    @DisplayName("no toca un premio reciente: puede estar en curso el crédito del pedido")
    void skipsARecentReward() {
        UUID attempt = won(TestOrganization.ID, Duration.ofSeconds(5));

        job.retryPending();

        assertThat(rewards.calls()).isEmpty();
        assertThat(rewardStatusOf(TestOrganization.ID, attempt)).isEqualTo(ChestRewardStatus.PENDING);
    }

    @Test
    @DisplayName("mientras Accounting no responda el premio sigue pendiente, sin perderse")
    void keepsRetryingWhileAccountingIsDown() {
        UUID attempt = won(TestOrganization.ID, Duration.ofMinutes(5));
        rewards.goDown();

        job.retryPending();
        assertThat(rewardStatusOf(TestOrganization.ID, attempt)).isEqualTo(ChestRewardStatus.PENDING);

        rewards.recover();
        job.retryPending();
        assertThat(rewardStatusOf(TestOrganization.ID, attempt)).isEqualTo(ChestRewardStatus.CONFIRMED);
        assertThat(rewards.creditedAttempts()).isEqualTo(1);
    }

    @Test
    @DisplayName("un rechazo definitivo deja de reintentarse")
    void stopsAfterARejection() {
        UUID attempt = won(TestOrganization.ID, Duration.ofMinutes(5));
        rewards.reject("ACCOUNTING_CHEST_ATTEMPT_CONFLICT");

        job.retryPending();
        job.retryPending();

        assertThat(rewardStatusOf(TestOrganization.ID, attempt)).isEqualTo(ChestRewardStatus.FAILED);
        assertThat(rewards.calls()).hasSize(1);
    }

    @Test
    @DisplayName("respeta el tope por corrida, empezando por el más viejo")
    void honoursTheBatchSize() {
        UUID oldest = won(TestOrganization.ID, Duration.ofMinutes(10));
        won(TestOrganization.ID, Duration.ofMinutes(5));

        job.retryPending();

        assertThat(rewards.calls()).singleElement()
                .satisfies(credit -> assertThat(credit.attemptId()).isEqualTo(oldest));
    }

    @Test
    @DisplayName("no acredita intentos sin premio pendiente")
    void ignoresAttemptsWithoutReward() {
        OrganizationContext.withOrganization(TestOrganization.ID, () -> {
            ChestAttemptEntity lost = openAttempt();
            lost.setState(ChestAttemptState.LOST);
            lost.setResolvedAt(Instant.now().minus(Duration.ofMinutes(5)));
            attempts.save(lost);
        });

        job.retryPending();

        assertThat(rewards.calls()).isEmpty();
    }

    private UUID won(UUID organizationId, Duration age) {
        return OrganizationContext.withOrganization(organizationId, () -> {
            ChestAttemptEntity attempt = openAttempt();
            attempt.setState(ChestAttemptState.WON);
            attempt.setRewardStatus(ChestRewardStatus.PENDING);
            attempt.setRewardAmount(new BigDecimal("2"));
            attempt.setResolvedAt(Instant.now().minus(age));
            return attempts.save(attempt).getId();
        });
    }

    private ChestAttemptEntity openAttempt() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseCohortId);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        studentCourses.save(enrollment);
        configs.save(enabledConfig(OrganizationContext.requireCurrent(), courseCohortId));
        return store.create(courseCohortId, studentId);
    }

    private ChestRewardStatus rewardStatusOf(UUID organizationId, UUID attempt) {
        return OrganizationContext.withOrganization(organizationId,
                () -> attempts.findById(attempt).orElseThrow().getRewardStatus());
    }
}
