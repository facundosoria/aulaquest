package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionOpeningService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionOpeningWriter;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * A due {@code SCHEDULED} auction opens exactly once, revalidated at the
 * opening and with its stored prize frozen (US-8394 T03, Task-8410). The
 * cohort cutoff comes from Cursos, so it is looked up with no transaction
 * active. The writer skips, without touching the row, an auction edited or
 * cancelled after the sweep read it. Runs on H2 here and on PostgreSQL in
 * {@link AuctionOpeningPostgresTest}.
 */
@SpringBootTest
@DisplayName("Scheduled auctions open exactly once (US-8394 T03)")
class AuctionOpeningAcceptanceTest {

    private static final String COURSE_ID = "T8410_OPENING";
    private static final String TEMPLATE_ID = "t8410-opening-shield";
    /** Cohort end date 2026-10-31 cuts at 2026-11-01T00:00 Buenos Aires, 03:00 UTC. */
    private static final LocalDate COHORT_END = LocalDate.of(2026, 10, 31);
    private static final LocalDateTime START = LocalDateTime.of(2026, 10, 25, 9, 0);
    /** Seven minutes after the scheduled start, so the actual opening differs from it. */
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 25, 9, 7);
    private static final int DURATION = 120;
    private static final int RACERS = 4;
    /** Cutoff of {@link #COHORT_END} in the UTC application clock. */
    private static final LocalDateTime CUTOFF = LocalDateTime.of(2026, 11, 1, 3, 0);

    @MockitoBean private CourseCohortClient cohorts;
    @MockitoBean private Clock clock;

    @Autowired private AuctionOpeningService opening;
    @Autowired private AuctionOpeningWriter writer;
    @Autowired private AuctionRepository auctions;
    @Autowired private BaseTemplateRepository templates;

    /** Whether a transaction was active at each Cursos cutoff lookup. */
    private final List<Boolean> lookupsInTransaction = Collections.synchronizedList(new ArrayList<>());
    private Long templateKey;

    @BeforeEach
    void setUp() {
        at(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(cohorts.findCohortEndDate(COURSE_ID)).thenAnswer(invocation -> {
            lookupsInTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return Optional.of(COHORT_END);
        });
        templateKey = templates.saveAndFlush(BaseTemplateEntity.builder()
                .templateId(TEMPLATE_ID).itemType(ItemType.SHIELD)
                .name("Template shield").description("Template description")
                .defaultCoinPrice(700).defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .active(true).deleted(false).build()).getId();
    }

    @AfterEach
    void cleanUp() {
        auctions.findAll().stream()
                .filter(auction -> COURSE_ID.equals(auction.getCourseId()))
                .forEach(auctions::delete);
        templates.deleteById(templateKey);
    }

    @Test
    void sweep_should_openOnlyDueScheduledAuctions_fromTheActualOpening_and_touchNoOtherRow() {
        AuctionEntity due = scheduled(START, DURATION);
        AuctionEntity dueExactlyNow = scheduled(NOW, DURATION);
        AuctionEntity future = scheduled(NOW.plusMinutes(1), DURATION);
        AuctionEntity draft = saved(AuctionStatus.DRAFT, null, DURATION);
        AuctionEntity cancelled = saved(AuctionStatus.CANCELLED, START, DURATION);

        opening.openDueAuctions();

        assertOpened(due, NOW, NOW.plusMinutes(DURATION));
        assertOpened(dueExactlyNow, NOW, NOW.plusMinutes(DURATION));
        assertUnchanged(future, AuctionStatus.SCHEDULED);
        assertUnchanged(draft, AuctionStatus.DRAFT);
        assertUnchanged(cancelled, AuctionStatus.CANCELLED);
        assertThat(lookupsInTransaction).isNotEmpty().containsOnly(false);
    }

    @Test
    void repeatedSweeps_should_openTheAuctionOnce() {
        AuctionEntity due = scheduled(START, DURATION);

        opening.openDueAuctions();
        at(NOW.plusMinutes(1));
        opening.openDueAuctions();

        assertOpened(due, NOW, NOW.plusMinutes(DURATION));
    }

    @Test
    void concurrentSweeps_should_produceASingleTransition_and_neverFail() throws Exception {
        AuctionEntity due = scheduled(START, DURATION);
        CyclicBarrier allRevalidated = new CyclicBarrier(RACERS);
        doAnswer(invocation -> {
            lookupsInTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            allRevalidated.await(10, TimeUnit.SECONDS);
            return Optional.of(COHORT_END);
        }).when(cohorts).findCohortEndDate(COURSE_ID);
        ExecutorService pool = Executors.newFixedThreadPool(RACERS);
        try {
            List<Future<?>> runs = new ArrayList<>();
            for (int i = 0; i < RACERS; i++) {
                runs.add(pool.submit(() -> opening.openDueAuctions()));
            }
            for (Future<?> run : runs) {
                run.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertOpened(due, NOW, NOW.plusMinutes(DURATION));
        assertThat(lookupsInTransaction).hasSize(RACERS).containsOnly(false);
    }

    @Test
    void opening_should_freezeTheStoredSnapshot_when_theTemplateChangedAfterScheduling() {
        AuctionEntity due = scheduled(START, DURATION);
        AuctionItemSnapshot stored = due.getItemSnapshot();
        BaseTemplateEntity template = templates.findById(templateKey).orElseThrow();
        template.setName("Renamed shield");
        template.setDescription("Changed description");
        template.setDefaultCharges(9);
        template.setDefaultApplicableChallenges(ChallengeApplicability.ALL);
        templates.saveAndFlush(template);

        opening.openDueAuctions();

        AuctionEntity opened = assertOpened(due, NOW, NOW.plusMinutes(DURATION));
        assertThat(opened.getItemSnapshot()).isEqualTo(stored);
        assertThat(opened.getItemSnapshot().getItemName()).isEqualTo("Professor shield");
        assertThat(opened.getItemSnapshot().getCharges()).isEqualTo(3);
        assertThat(opened.isSnapshotFrozen()).isTrue();
    }

    @Test
    void opening_should_keepTheAuctionScheduled_when_theCohortIsDisabled() {
        doReturn(Optional.empty()).when(cohorts).findCohortEndDate(COURSE_ID);
        AuctionEntity due = scheduled(START, DURATION);

        opening.openDueAuctions();

        assertUnchanged(due, AuctionStatus.SCHEDULED);
    }

    @Test
    void opening_should_keepTheAuctionScheduled_when_theBaseTemplateIsInactive() {
        BaseTemplateEntity template = templates.findById(templateKey).orElseThrow();
        template.setActive(false);
        templates.saveAndFlush(template);
        AuctionEntity due = scheduled(START, DURATION);

        opening.openDueAuctions();

        assertUnchanged(due, AuctionStatus.SCHEDULED);
    }

    @Test
    void opening_should_keepTheAuctionScheduled_when_theBaseTemplateIsDeleted() {
        BaseTemplateEntity template = templates.findById(templateKey).orElseThrow();
        template.setDeleted(true);
        templates.saveAndFlush(template);
        AuctionEntity due = scheduled(START, DURATION);

        opening.openDueAuctions();

        assertUnchanged(due, AuctionStatus.SCHEDULED);
    }

    @Test
    void opening_should_keepTheAuctionScheduled_when_theFullDurationFromNowEndsAfterTheCutoff() {
        LocalDateTime lateNow = LocalDateTime.of(2026, 11, 1, 1, 1);
        at(lateNow);
        AuctionEntity expired = scheduled(lateNow.minusMinutes(1), DURATION);

        opening.openDueAuctions();

        assertUnchanged(expired, AuctionStatus.SCHEDULED);
    }

    @Test
    void opening_should_open_when_theFullDurationFromNowEndsExactlyAtTheCutoff() {
        LocalDateTime lastMinute = LocalDateTime.of(2026, 11, 1, 1, 0);
        at(lastMinute);
        AuctionEntity due = scheduled(lastMinute.minusMinutes(30), DURATION);

        opening.openDueAuctions();

        assertOpened(due, lastMinute, LocalDateTime.of(2026, 11, 1, 3, 0));
    }

    @Test
    void opening_should_keepTheAuctionScheduled_and_retryNextTick_when_cursosIsUnavailable() {
        doThrow(new CourseServiceUnavailableException()).when(cohorts).findCohortEndDate(COURSE_ID);
        AuctionEntity due = scheduled(START, DURATION);

        opening.openDueAuctions();

        assertUnchanged(due, AuctionStatus.SCHEDULED);

        doReturn(Optional.of(COHORT_END)).when(cohorts).findCohortEndDate(COURSE_ID);
        at(NOW.plusMinutes(1));
        opening.openDueAuctions();

        assertOpened(due, NOW.plusMinutes(1), NOW.plusMinutes(1 + DURATION));
    }

    @Test
    void writer_should_skip_and_leaveTheRowUntouched_when_theAuctionWasEditedAfterTheSweepRead() {
        AuctionEntity swept = scheduled(START, DURATION);
        AuctionEntity edit = auctions.findById(swept.getId()).orElseThrow();
        edit.setDurationMinutes(DURATION + 30);
        AuctionEntity edited = auctions.saveAndFlush(edit);
        assertThat(edited.getVersion()).isEqualTo(swept.getVersion() + 1);

        assertThat(writer.open(swept.getId(), swept.getVersion(), CUTOFF))
                .isEqualTo(AuctionOpeningWriter.Outcome.SKIPPED);

        assertUnchanged(edited, AuctionStatus.SCHEDULED);
        assertThat(auctions.findById(swept.getId()).orElseThrow().getDurationMinutes()).isEqualTo(DURATION + 30);
    }

    @Test
    void writer_should_skip_and_leaveTheRowUntouched_when_theAuctionWasCancelledAfterTheSweepRead() {
        AuctionEntity swept = scheduled(START, DURATION);
        AuctionEntity cancel = auctions.findById(swept.getId()).orElseThrow();
        cancel.transitionTo(AuctionStatus.CANCELLED);
        AuctionEntity cancelled = auctions.saveAndFlush(cancel);

        assertThat(writer.open(swept.getId(), swept.getVersion(), CUTOFF))
                .isEqualTo(AuctionOpeningWriter.Outcome.SKIPPED);
        assertThat(writer.open(swept.getId(), cancelled.getVersion(), CUTOFF))
                .as("the status alone rejects it, even with the current version")
                .isEqualTo(AuctionOpeningWriter.Outcome.SKIPPED);

        assertUnchanged(cancelled, AuctionStatus.CANCELLED);
    }

    private void at(LocalDateTime instant) {
        when(clock.instant()).thenReturn(instant.toInstant(ZoneOffset.UTC));
    }

    private AuctionEntity assertOpened(AuctionEntity original, LocalDateTime startsAt, LocalDateTime endsAt) {
        AuctionEntity stored = auctions.findById(original.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(stored.getStartsAt()).isEqualTo(startsAt);
        assertThat(stored.getEndsAt()).isEqualTo(endsAt);
        assertThat(stored.getScheduledStartAt()).isEqualTo(original.getScheduledStartAt());
        assertThat(stored.getDurationMinutes()).isEqualTo(original.getDurationMinutes());
        assertThat(stored.getItemSnapshot()).isEqualTo(original.getItemSnapshot());
        assertThat(stored.isSnapshotFrozen()).isTrue();
        assertThat(stored.getVersion()).isEqualTo(original.getVersion() + 1);
        return stored;
    }

    private void assertUnchanged(AuctionEntity original, AuctionStatus status) {
        AuctionEntity stored = auctions.findById(original.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(status);
        assertThat(stored.getStartsAt()).isEqualTo(original.getStartsAt());
        assertThat(stored.getEndsAt()).isEqualTo(original.getEndsAt());
        assertThat(stored.getScheduledStartAt()).isEqualTo(original.getScheduledStartAt());
        assertThat(stored.getItemSnapshot()).isEqualTo(original.getItemSnapshot());
        assertThat(stored.isSnapshotFrozen()).isEqualTo(original.isSnapshotFrozen());
        assertThat(stored.getVersion()).isEqualTo(original.getVersion());
    }

    private AuctionEntity scheduled(LocalDateTime start, int duration) {
        return saved(AuctionStatus.SCHEDULED, start, duration);
    }

    private AuctionEntity saved(AuctionStatus status, LocalDateTime start, int duration) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy("prof-1");
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setMode(AuctionMode.VISIBLE);
        auction.setDurationMinutes(duration);
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId(TEMPLATE_ID)
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        if (status == AuctionStatus.SCHEDULED) {
            auction.schedule(start);
        } else if (status == AuctionStatus.CANCELLED) {
            auction.schedule(start);
            auction.transitionTo(AuctionStatus.CANCELLED);
        }
        return auctions.saveAndFlush(auction);
    }
}
