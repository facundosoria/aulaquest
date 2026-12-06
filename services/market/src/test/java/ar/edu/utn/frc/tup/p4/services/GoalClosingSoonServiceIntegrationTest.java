package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalUpdateRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import ar.edu.utn.frc.tup.p4.services.impl.GoalClosingSoonServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for {@link GoalClosingSoonService} verifying closing-soon
 * notification detection, border conditions, single-notice guarantees,
 * multi-threaded race conditions, late publication, and deadline extension resets
 * (US-9479 T03 / Task-9561).
 */
@SpringBootTest
@DisplayName("US-9479 T03: goal closing soon service integration")
class GoalClosingSoonServiceIntegrationTest {

    private static final String COURSE_ID = "COURSE_CLOSING_SOON_TEST";
    private static final String PROFESSOR_ID = "prof-test";

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private GoalClosingSoonService closingSoonService;

    @Autowired
    private GoalManageService goalManageService;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalNotificationRepository goalNotificationRepository;

    @Autowired
    private Clock clock;

    @Autowired
    private GoalNotificationPublisher goalNotificationPublisher;

    @Autowired
    private GoalProperties goalProperties;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<Long> createdGoalIds = new ArrayList<>();
    private final List<Long> createdNotificationIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    @AfterEach
    void cleanUp() {
        for (Long notifId : createdNotificationIds) {
            goalNotificationRepository.deleteById(notifId);
        }
        createdNotificationIds.clear();

        for (Long goalId : createdGoalIds) {
            List<GoalNotificationEntity> notifications = goalNotificationRepository.findByGoalId(goalId);
            goalNotificationRepository.deleteAll(notifications);
            goalRepository.deleteById(goalId);
        }
        createdGoalIds.clear();
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS);
    }

    private GoalEntity createGoal(GoalStatus status, LocalDateTime closesAt, boolean deleted) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title("Meta cierre próximo " + UUID.randomUUID())
                .description("Prueba integración closing soon")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Beneficio prueba")
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("500.00"))
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(closesAt)
                .status(status)
                .deleted(deleted)
                .publishedAt(status == GoalStatus.OPEN ? now().minusDays(1) : null)
                .build();
        GoalEntity saved = goalRepository.saveAndFlush(goal);
        createdGoalIds.add(saved.getId());
        return saved;
    }

    private List<GoalNotificationEntity> closingSoonNotificationsOf(Long goalId) {
        return goalNotificationRepository.findByGoalId(goalId).stream()
                .filter(n -> n.getEventType() == GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON)
                .toList();
    }

    @Test
    @DisplayName("Un solo aviso: dos llamadas seguidas a notifyClosingSoon() generan una sola intención")
    void twoConsecutiveSweeps_shouldGenerateExactlyOneNotificationIntent() {
        LocalDateTime now = now();
        GoalEntity goal = createGoal(GoalStatus.OPEN, now.plusHours(10), false);

        closingSoonService.notifyClosingSoon();
        closingSoonService.notifyClosingSoon();

        List<GoalNotificationEntity> notices = closingSoonNotificationsOf(goal.getId());
        assertThat(notices).hasSize(1);
        assertThat(notices.get(0).getGoalId()).isEqualTo(goal.getId());

        GoalEntity reloaded = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt()).isNotNull();
    }

    @Test
    @DisplayName("Un solo aviso: dos hilos concurrentes sobre la misma meta generan una sola intención")
    void concurrentSweeps_racingOnSameGoal_shouldProduceExactlyOneNotificationIntent() throws Exception {
        LocalDateTime now = now();
        GoalEntity goal = createGoal(GoalStatus.OPEN, now.plusHours(8), false);

        int threadCount = 2;
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    try {
                        start.await(10, TimeUnit.SECONDS);
                        closingSoonService.notifyClosingSoon();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException(e);
                    }
                }));
            }

            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            for (Future<?> f : futures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdown();
        }

        List<GoalNotificationEntity> notices = closingSoonNotificationsOf(goal.getId());
        assertThat(notices).hasSize(1);

        GoalEntity reloaded = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt()).isNotNull();
    }

    @Test
    @DisplayName("Ventana: fuera de la ventana (más de 24h) no avisa")
    void outsideWindow_moreThan24Hours_shouldNotNotify() {
        LocalDateTime now = now();
        GoalEntity goal = createGoal(GoalStatus.OPEN, now.plusHours(25), false);

        closingSoonService.notifyClosingSoon();

        List<GoalNotificationEntity> notices = closingSoonNotificationsOf(goal.getId());
        assertThat(notices).isEmpty();

        GoalEntity reloaded = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt()).isNull();
    }

    @Test
    @DisplayName("Ventana: justo en el borde superior (now + 24h) avisa")
    void exactBoundary_nowPlus24Hours_shouldNotify() {
        LocalDateTime now = now();
        GoalEntity goal = createGoal(GoalStatus.OPEN, now.plusHours(24), false);

        closingSoonService.notifyClosingSoon();

        List<GoalNotificationEntity> notices = closingSoonNotificationsOf(goal.getId());
        assertThat(notices).hasSize(1);

        GoalEntity reloaded = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt()).isNotNull();
    }

    @Test
    @DisplayName("Ventana: ya cerrada (closesAt <= now) no avisa")
    void alreadyExpired_shouldNotNotify() {
        LocalDateTime now = now();
        GoalEntity expiredGoal = createGoal(GoalStatus.OPEN, now.minusMinutes(5), false);

        closingSoonService.notifyClosingSoon();

        List<GoalNotificationEntity> notices = closingSoonNotificationsOf(expiredGoal.getId());
        assertThat(notices).isEmpty();

        GoalEntity reloaded = goalRepository.findById(expiredGoal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt()).isNull();
    }

    @Test
    @DisplayName("Ventana: meta no OPEN (DRAFT o SETTLING) no avisa")
    void nonOpenGoal_shouldNotNotify() {
        LocalDateTime now = now();
        GoalEntity draftGoal = createGoal(GoalStatus.DRAFT, now.plusHours(10), false);
        GoalEntity settlingGoal = createGoal(GoalStatus.SETTLING, now.plusHours(10), false);

        closingSoonService.notifyClosingSoon();

        assertThat(closingSoonNotificationsOf(draftGoal.getId())).isEmpty();
        assertThat(closingSoonNotificationsOf(settlingGoal.getId())).isEmpty();
    }

    @Test
    @DisplayName("Ventana: meta cancelada (status CANCELLED) no recibe el aviso de 24 h")
    void cancelledGoal_shouldNotReceiveClosingSoonNotice() {
        LocalDateTime now = now();
        GoalEntity cancelledGoal = createGoal(GoalStatus.CANCELLED, now.plusHours(10), false);

        closingSoonService.notifyClosingSoon();

        assertThat(closingSoonNotificationsOf(cancelledGoal.getId())).isEmpty();

        GoalEntity reloaded = goalRepository.findById(cancelledGoal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt()).isNull();
    }

    @Test
    @DisplayName("Ventana: meta borrada (deleted=true) no avisa")
    void deletedGoal_shouldNotNotify() {
        LocalDateTime now = now();
        GoalEntity deletedGoal = createGoal(GoalStatus.OPEN, now.plusHours(10), true);

        closingSoonService.notifyClosingSoon();

        assertThat(closingSoonNotificationsOf(deletedGoal.getId())).isEmpty();
    }

    @Test
    @DisplayName("Extensión: extender después del aviso resetea el flag y vuelve a avisar en la ventana nueva")
    void extensionAfterNotice_resetsFlag_andNotifiesAgainInNewWindow() {
        LocalDateTime now = now();
        GoalEntity goal = createGoal(GoalStatus.OPEN, now.plusHours(10), false);

        // Primera pasada: entra en la ventana y avisa
        closingSoonService.notifyClosingSoon();
        assertThat(closingSoonNotificationsOf(goal.getId())).hasSize(1);
        GoalEntity reloadedFirst = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloadedFirst.getClosingSoonNotifiedAt()).isNotNull();

        // Extender fecha de cierre a una fecha posterior fuera de la ventana actual (now + 48h)
        LocalDateTime extendedClosesAt = now.plusHours(48);
        goalManageService.update(TestOrganizations.ORG_A, COURSE_ID, goal.getId(), GoalUpdateRequestDto.builder()
                .closesAt(extendedClosesAt)
                .build());

        GoalEntity reloadedExtended = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloadedExtended.getClosesAt()).isEqualTo(extendedClosesAt);
        assertThat(reloadedExtended.getClosingSoonNotifiedAt()).isNull();

        // Barrido mientras sigue fuera de la ventana (48h): no genera segunda intención
        closingSoonService.notifyClosingSoon();
        assertThat(closingSoonNotificationsOf(goal.getId())).hasSize(1);

        // Cuando la nueva fecha entra en la ventana de 24h (simulado ajustando closesAt a now + 12h)
        goalManageService.update(TestOrganizations.ORG_A, COURSE_ID, goal.getId(), GoalUpdateRequestDto.builder()
                .closesAt(now.plusHours(12))
                .build());

        closingSoonService.notifyClosingSoon();

        List<GoalNotificationEntity> allNotices = closingSoonNotificationsOf(goal.getId());
        assertThat(allNotices).hasSize(2);

        GoalEntity reloadedSecond = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloadedSecond.getClosingSoonNotifiedAt()).isNotNull();
    }

    @Test
    @DisplayName("Extensión: acortar o no tocar el cierre no resetea el flag")
    void shorteningClosesAt_doesNotResetFlag() {
        LocalDateTime now = now();
        GoalEntity goal = createGoal(GoalStatus.OPEN, now.plusHours(15), false);

        closingSoonService.notifyClosingSoon();
        assertThat(closingSoonNotificationsOf(goal.getId())).hasSize(1);

        GoalEntity afterFirst = goalRepository.findById(goal.getId()).orElseThrow();
        LocalDateTime firstNotifiedAt = afterFirst.getClosingSoonNotifiedAt();
        assertThat(firstNotifiedAt).isNotNull();

        // Acortar cierre a now + 5h
        LocalDateTime shortenedClosesAt = now.plusHours(5);
        goalManageService.update(TestOrganizations.ORG_A, COURSE_ID, goal.getId(), GoalUpdateRequestDto.builder()
                .closesAt(shortenedClosesAt)
                .build());

        GoalEntity afterShortening = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(afterShortening.getClosesAt()).isEqualTo(shortenedClosesAt);
        assertThat(afterShortening.getClosingSoonNotifiedAt()).isEqualTo(firstNotifiedAt);

        // Siguiente pasada no duplica
        closingSoonService.notifyClosingSoon();
        assertThat(closingSoonNotificationsOf(goal.getId())).hasSize(1);
    }

    @Test
    @DisplayName("Publicación tardía: una meta publicada con menos de 24 h avisa en la primera pasada")
    void latePublication_withLessThan24HoursDeadline_notifiesOnFirstSweep() {
        LocalDateTime now = now();
        // Publicada con solo 6 horas restantes
        GoalEntity lateGoal = createGoal(GoalStatus.OPEN, now.plusHours(6), false);

        closingSoonService.notifyClosingSoon();

        List<GoalNotificationEntity> notices = closingSoonNotificationsOf(lateGoal.getId());
        assertThat(notices).hasSize(1);
        assertThat(notices.get(0).getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON);

        GoalEntity reloaded = goalRepository.findById(lateGoal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt()).isNotNull();
    }

    @Test
    @DisplayName("Zona horaria: reloj en America/Argentina/Buenos_Aires "
            + "evalúa en UTC y persiste timestamp UTC")
    void nonUtcClock_evaluatesInUtcAndPersistsUtcTimestamp() {
        // Instant: 2026-10-17T12:00:00Z, deadline: 2026-10-18T11:00:00 UTC (23h)
        Instant instant = Instant.parse("2026-10-17T12:00:00Z");
        Clock buenosAiresClock = Clock.fixed(instant, ZoneId.of("America/Argentina/Buenos_Aires"));

        GoalClosingSoonServiceImpl customService = new GoalClosingSoonServiceImpl(
                goalRepository,
                goalNotificationPublisher,
                goalProperties,
                transactionTemplate,
                buenosAiresClock
        );

        LocalDateTime closesAtUtc = LocalDateTime.of(2026, 10, 18, 11, 0, 0);
        GoalEntity goal = createGoal(GoalStatus.OPEN, closesAtUtc, false);

        customService.notifyClosingSoon();

        List<GoalNotificationEntity> notices = closingSoonNotificationsOf(goal.getId());
        assertThat(notices).hasSize(1);
        assertThat(notices.get(0).getEventType())
                .isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON);

        GoalEntity reloaded = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt())
                .isEqualTo(LocalDateTime.of(2026, 10, 17, 12, 0, 0));
    }
}
