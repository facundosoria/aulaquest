package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxAuctionNoticeEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionNoticeEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AuctionBidHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionNoticeRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticeDispatchService;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionNoticePublisherImpl;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionClosureWriter;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementCloser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * US-8395 / Task-11471 on the real Spring context: auction notices are
 * written with the confirmed change and only then, keep a stable event id on
 * replay, never announce a pending leader nor anything in a blind phase, and
 * never announce {@code CLOSED} while the settlement is pending.
 */
@SpringBootTest
@DisplayName("Task-11471: avisos de subasta por outbox de punta a punta")
class AuctionNoticeAcceptanceTest {

    private static final String COURSE_ID = "COURSE_T11471_NOTICES";
    private static final String STUDENT_A = "usr-t11471-a";
    private static final String STUDENT_B = "usr-t11471-b";
    private static final String FINGERPRINT = "a".repeat(64);

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private AuctionNoticeRepository notices;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private AuctionBidHoldEventHandler holdHandler;
    @Autowired private AuctionNoticePublisher publisher;
    @Autowired private AuctionNoticeDispatchService dispatch;
    @Autowired private AuctionClosureWriter closureWriter;
    @Autowired private AuctionSettlementCloser settlementCloser;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper mapper;

    private final List<UUID> seeded = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (UUID id : seeded) {
            jdbc.update("delete from outbox_events where aggregate_type = ? and aggregate_id in "
                    + "(select id from auction_notices where auction_id = ?)",
                    OutboxAuctionNoticeEventPublisher.AGGREGATE_AUCTION_NOTICE, id);
            jdbc.update("delete from auction_notices where auction_id = ?", id);
            jdbc.update("delete from auction_settlement_steps where auction_id = ?", id);
            jdbc.update("delete from auction_winner_candidates where auction_id = ?", id);
            jdbc.update("delete from auction_winner_resolutions where auction_id = ?", id);
            jdbc.update("delete from auction_bid_revisions where auction_id = ?", id);
            jdbc.update("delete from auction_bid_attempts where auction_id = ?", id);
            jdbc.update("delete from auction_bids where auction_id = ?", id);
            jdbc.update("delete from auctions where id = ?", id);
        }
    }

    @Test
    @DisplayName("Oferta superada: se escribe con la confirmación de la nueva líder, en la misma transacción")
    void confirmedNewLeader_writesOutbidWithTheConfirmation() throws Exception {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
        confirmed(auction, STUDENT_A, "150.00");
        AuctionBidEntity pending = pendingBid(auction, STUDENT_B, "180.00");

        assertThat(outbid(auction)).as("pending create announces no leader").isEmpty();

        holdHandler.applyHoldResult(pending.getId(),
                new BankHoldResultDto.Granted("corr-b", "hld-b", Instant.now().plusSeconds(3600)));

        AuctionNoticeEntity notice = onlyNotice(auction, AuctionNoticeType.AUCTION_OUTBID);
        Long revisionId = jdbc.queryForObject(
                "select id from auction_bid_revisions where bid_id = ?", Long.class, pending.getId());
        String key = "AUCTION_OUTBID:" + auction.getId() + ":" + revisionId;
        assertThat(notice.getDedupeKey()).isEqualTo(key);
        assertThat(notice.getEventId()).isEqualTo(AuctionNoticePublisherImpl.eventIdOf(key));
        assertThat(notice.getStatus()).isEqualTo(AuctionNoticeStatus.DISPATCHED);
        OutboxEventEntity row = outbox.findById(notice.getEventId()).orElseThrow();
        assertThat(row.getAggregateType()).isEqualTo(OutboxAuctionNoticeEventPublisher.AGGREGATE_AUCTION_NOTICE);
        assertThat(row.getAggregateId()).isEqualTo(notice.getId());
        assertThat(row.getMessageKey()).isEqualTo(COURSE_ID);
        assertThat(row.getTopic()).isEqualTo("market.events");
        JsonNode envelope = mapper.readTree(row.getPayload());
        assertThat(envelope.path("event_id").asText()).isEqualTo(notice.getEventId().toString());
        JsonNode payload = envelope.path("payload");
        assertThat(payload.path("recipient_user_ids").toString()).isEqualTo("[\"" + STUDENT_A + "\"]");
        // Field names, not digits: ids and timestamps of the envelope may contain "150" or "180".
        List<String> payloadFields = new ArrayList<>();
        payload.fieldNames().forEachRemaining(payloadFields::add);
        assertThat(payloadFields).as("an outbid notice carries no amount, bidder or hold")
                .containsExactlyInAnyOrder("auction_id", "course_id", "item_name", "ends_at", "recipient_user_ids");
        assertThat(row.getPayload()).doesNotContain(STUDENT_B, "hld-");
    }

    @Test
    @DisplayName("Confirmaciones invertidas: la puja menor nunca lideró y no recibe un aviso de desplazamiento")
    void lowerBidConfirmedLast_doesNotAnnounceALeaderChange() {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
        AuctionBidEntity lower = pendingBid(auction, STUDENT_A, "150.00");
        AuctionBidEntity higher = pendingBid(auction, STUDENT_B, "180.00");

        holdHandler.applyHoldResult(higher.getId(),
                new BankHoldResultDto.Granted("corr-higher", "hld-higher", Instant.now().plusSeconds(3600)));
        holdHandler.applyHoldResult(lower.getId(),
                new BankHoldResultDto.Granted("corr-lower", "hld-lower", Instant.now().plusSeconds(3600)));

        assertThat(bids.findById(higher.getId()).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(bids.findById(lower.getId()).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.OUTBID);
        assertThat(outbid(auction)).isEmpty();
    }

    @Test
    @DisplayName("Reintento de la misma respuesta de Contabilidad: un solo aviso y un solo outbox")
    void replayedGrant_keepsOneNotice() {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
        confirmed(auction, STUDENT_A, "150.00");
        AuctionBidEntity pending = pendingBid(auction, STUDENT_B, "180.00");
        BankHoldResultDto.Granted granted = new BankHoldResultDto.Granted("corr-b", "hld-b",
                Instant.now().plusSeconds(3600));

        holdHandler.applyHoldResult(pending.getId(), granted);
        holdHandler.applyHoldResult(pending.getId(), granted);

        AuctionNoticeEntity notice = onlyNotice(auction, AuctionNoticeType.AUCTION_OUTBID);
        assertThat(outbox.findAll()).filteredOn(row -> notice.getId().equals(row.getAggregateId())
                && "AUCTION_NOTICE".equals(row.getAggregateType())).hasSize(1);
    }

    @Test
    @DisplayName("Aumento pendiente no anuncia líder; el aumento confirmado sí")
    void pendingIncrease_announcesNothingUntilConfirmed() {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
        confirmed(auction, STUDENT_A, "150.00");
        AuctionBidEntity b = confirmed(auction, STUDENT_B, "130.00");
        attempts.saveAndFlush(AuctionBidAttemptEntity.pending(auction.getOrganizationId(), auction.getId(), STUDENT_B, new BigDecimal("200.00"),
                "inc-b", FINGERPRINT));

        assertThat(outbid(auction)).isEmpty();

        holdHandler.applyIncreaseResult(b.getId(), new BankHoldIncreaseResultDto.Increased(b.getHoldId(),
                new BigDecimal("200.00")));

        assertThat(onlyNotice(auction, AuctionNoticeType.AUCTION_OUTBID)).isNotNull();
        assertThat(bids.findById(b.getId()).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
    }

    @Test
    @DisplayName("Privacidad: ni modo ciego ni fase final sellada generan aviso de superado")
    void blindPhases_announceNothing() {
        AuctionEntity blind = openAuction(AuctionMode.BLIND, 120, 0);
        confirmed(blind, STUDENT_A, "150.00");
        AuctionBidEntity blindPending = pendingBid(blind, STUDENT_B, "180.00");
        AuctionEntity sealed = openAuction(AuctionMode.VISIBLE, 10, 30);
        confirmed(sealed, STUDENT_A, "150.00");
        AuctionBidEntity sealedPending = pendingBid(sealed, STUDENT_B, "180.00");

        holdHandler.applyHoldResult(blindPending.getId(),
                new BankHoldResultDto.Granted("c1", "hld-blind", Instant.now().plusSeconds(3600)));
        holdHandler.applyHoldResult(sealedPending.getId(),
                new BankHoldResultDto.Granted("c2", "hld-sealed", Instant.now().plusSeconds(3600)));

        assertThat(bids.findById(blindPending.getId()).orElseThrow().getStatus()).isEqualTo(AuctionBidStatus.ACTIVE);
        assertThat(outbid(blind)).isEmpty();
        assertThat(outbid(sealed)).isEmpty();
    }

    @Test
    @DisplayName("Rollback del cambio: el aviso no persiste")
    void rolledBackChange_leavesNoNotice() {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
        AuctionBidEntity a = confirmed(auction, STUDENT_A, "150.00");
        a.setStatus(AuctionBidStatus.OUTBID);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            publisher.outbid(auction, List.of(a), 999L);
            status.setRollbackOnly();
        });

        assertThat(notices.findAll()).noneMatch(row -> auction.getId().equals(row.getAuctionId()));
        assertThat(outbox.findById(AuctionNoticePublisherImpl.eventIdOf(
                "AUCTION_OUTBID:" + auction.getId() + ":999"))).isEmpty();
    }

    @Test
    @DisplayName("CLOSED con liquidación pendiente no se anuncia; al confirmarse todo, uno solo aunque el barrido se repita")
    void closedAnnouncedOnlyWhenSettled_andOnce() {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
        AuctionBidEntity winner = confirmed(auction, STUDENT_A, "150.00");
        AuctionSettlementStepEntity step = steps.saveAndFlush(AuctionSettlementStepEntity.pending(auction.getOrganizationId(),
                auction.getId(),
                AuctionSettlementStepType.ITEM_CREDIT, winner.getId(), winner.getHoldId(), LocalDateTime.now()));
        jdbc.update("update auctions set status = 'RELEASING_LOSERS' where id = ?", auction.getId());
        dispatch.announceTerminalAuctions();
        jdbc.update("update auctions set status = 'CLOSED' where id = ?", auction.getId());

        dispatch.announceTerminalAuctions();
        assertThat(notices.findAll()).noneMatch(row -> auction.getId().equals(row.getAuctionId()));

        jdbc.update("update auction_settlement_steps set status = 'CONFIRMED' where id = ?", step.getId());
        dispatch.announceTerminalAuctions();
        dispatch.announceTerminalAuctions();

        AuctionNoticeEntity notice = onlyNotice(auction, AuctionNoticeType.AUCTION_CLOSED);
        assertThat(notice.getEventId()).isEqualTo(AuctionNoticePublisherImpl.eventIdOf(
                "AUCTION_CLOSED:" + auction.getId()));
        assertThat(outbox.findById(notice.getEventId()).orElseThrow().getPayload()).contains("\"SOLD\"");
    }

    @Test
    @DisplayName("Sin dispatcher por más de 24 h: el cierre desierto ya tiene outbox durable y no se duplica")
    void desertedClosing_recordsOutboxWithoutDispatcher() {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, -1, 0);

        closureWriter.close(auction.getId(), auction.getVersion());

        AuctionNoticeEntity notice = onlyNotice(auction, AuctionNoticeType.AUCTION_CLOSED);
        assertThat(outbox.findById(notice.getEventId()).orElseThrow().getPayload()).contains("\"DESERTED\"");
        jdbc.update("update auctions set updated_at = ? where id = ?", LocalDateTime.now().minusDays(2), auction.getId());
        dispatch.announceTerminalAuctions();
        assertThat(onlyNotice(auction, AuctionNoticeType.AUCTION_CLOSED).getEventId()).isEqualTo(notice.getEventId());
        assertThat(outbox.findById(notice.getEventId())).isPresent();
    }

    @Test
    @DisplayName("Liquidación finalizada: resultado y outbox se confirman juntos sin esperar al dispatcher")
    void settledClosing_recordsOutboxWithoutDispatcher() {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
        AuctionBidEntity winner = confirmed(auction, STUDENT_A, "150.00");
        AuctionWinnerResolutionEntity resolution = AuctionWinnerResolutionEntity.direct(auction.getOrganizationId(), auction.getId(),
                winner.getId(), winner.getAmount(), LocalDateTime.now());
        resolution.markSettlementRegistered(LocalDateTime.now());
        resolutions.saveAndFlush(resolution);
        AuctionSettlementStepEntity step = steps.saveAndFlush(AuctionSettlementStepEntity.pending(auction.getOrganizationId(),
                auction.getId(),
                AuctionSettlementStepType.ITEM_CREDIT, winner.getId(), winner.getHoldId(), LocalDateTime.now()));
        jdbc.update("update auctions set status = 'RELEASING_LOSERS' where id = ?", auction.getId());
        settlementCloser.closeIfSettled(auction.getId());
        assertThat(notices.findAll()).noneMatch(row -> auction.getId().equals(row.getAuctionId()));

        jdbc.update("update auction_settlement_steps set status = 'CONFIRMED' where id = ?", step.getId());
        settlementCloser.closeIfSettled(auction.getId());

        AuctionNoticeEntity notice = onlyNotice(auction, AuctionNoticeType.AUCTION_CLOSED);
        assertThat(outbox.findById(notice.getEventId()).orElseThrow().getPayload())
                .contains("\"SOLD\"", STUDENT_A);
        jdbc.update("update auctions set updated_at = ? where id = ?", LocalDateTime.now().minusDays(2), auction.getId());
        settlementCloser.closeIfSettled(auction.getId());
        dispatch.announceTerminalAuctions();
        assertThat(onlyNotice(auction, AuctionNoticeType.AUCTION_CLOSED).getEventId()).isEqualTo(notice.getEventId());
    }

    @Test
    @DisplayName("Rollback del cierre: no se confirma ni el estado terminal ni su aviso u outbox")
    void rolledBackClosing_leavesNoTerminalStateOrNotice() {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, -1, 0);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            closureWriter.close(auction.getId(), auction.getVersion());
            status.setRollbackOnly();
        });

        assertThat(auctions.findById(auction.getId()).orElseThrow().getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(notices.findAll()).noneMatch(row -> auction.getId().equals(row.getAuctionId()));
        assertThat(outbox.findById(AuctionNoticePublisherImpl.eventIdOf(
                "AUCTION_CLOSED:" + auction.getId()))).isEmpty();
    }

    @Test
    @DisplayName("Desierta: el barrido anuncia DESERTED una sola vez desde el estado terminal confirmado")
    void desertedAnnouncedOnceBySweep() {
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
        jdbc.update("update auctions set status = 'MARKED_DESERTED' where id = ?", auction.getId());

        dispatch.announceTerminalAuctions();
        dispatch.announceTerminalAuctions();

        AuctionNoticeEntity notice = onlyNotice(auction, AuctionNoticeType.AUCTION_CLOSED);
        assertThat(outbox.findById(notice.getEventId()).orElseThrow().getPayload()).contains("\"DESERTED\"");
    }

    @Test
    @DisplayName("Apertura: PENDING con la apertura; el despacho resuelve alumnos sin el docente y no duplica")
    void opening_isDispatchedOnceWithTheCourseStudents() throws Exception {
        when(courseCohortClient.listCohortStudents(org.mockito.ArgumentMatchers.any(), anyString())).thenReturn(CohortStudentRoster.unavailable());
        AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                publisher.opened(auctions.findById(auction.getId()).orElseThrow()));

        dispatch.dispatchPendingNotices();
        AuctionNoticeEntity waiting = onlyNotice(auction, AuctionNoticeType.AUCTION_OPENED);
        assertThat(waiting.getStatus()).isEqualTo(AuctionNoticeStatus.PENDING);
        assertThat(waiting.getAttempts()).isEqualTo(1);
        assertThat(outbox.findById(waiting.getEventId())).isEmpty();

        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(new CohortStudentRoster(true, List.of(
                new CohortStudent(STUDENT_B, "B"), new CohortStudent(STUDENT_A, "A"),
                new CohortStudent("prof-t11471", "Prof"))));
        dispatch.dispatchPendingNotices();
        dispatch.dispatchPendingNotices();

        AuctionNoticeEntity sent = onlyNotice(auction, AuctionNoticeType.AUCTION_OPENED);
        assertThat(sent.getStatus()).isEqualTo(AuctionNoticeStatus.DISPATCHED);
        JsonNode payload = mapper.readTree(outbox.findById(sent.getEventId()).orElseThrow().getPayload())
                .path("payload");
        assertThat(payload.path("recipient_user_ids").toString())
                .isEqualTo("[\"" + STUDENT_A + "\",\"" + STUDENT_B + "\"]");
        assertThat(payload.path("mode").asText()).isEqualTo("VISIBLE");
    }

    @Test
    @DisplayName("Medición: el cambio de líder queda publicado por el contrato en menos de 2 s (transporte mock)")
    void leaderChange_isObservableWithinTwoSeconds() throws Exception {
        int samples = 20;
        long[] latencies = new long[samples];
        for (int i = 0; i < samples; i++) {
            AuctionEntity auction = openAuction(AuctionMode.VISIBLE, 120, 0);
            confirmed(auction, STUDENT_A, "150.00");
            AuctionBidEntity pending = pendingBid(auction, STUDENT_B, "180.00");
            long started = System.nanoTime();
            holdHandler.applyHoldResult(pending.getId(),
                    new BankHoldResultDto.Granted("corr-" + i, "hld-m-" + i, Instant.now().plusSeconds(3600)));
            UUID eventId = onlyNotice(auction, AuctionNoticeType.AUCTION_OUTBID).getEventId();
            await().pollInterval(Duration.ofMillis(5)).atMost(Duration.ofSeconds(2)).until(() ->
                    outbox.findById(eventId).map(OutboxEventEntity::isProcessed).orElse(false));
            latencies[i] = Duration.ofNanos(System.nanoTime() - started).toMillis();
        }
        long[] sorted = Arrays.stream(latencies).sorted().toArray();
        long p50 = sorted[samples / 2];
        long p95 = sorted[(int) Math.ceil(samples * 0.95) - 1];
        long max = sorted[samples - 1];
        String evidence = "transport=mock samples=" + samples + " p50_ms=" + p50 + " p95_ms=" + p95
                + " max_ms=" + max;
        Files.writeString(Path.of("target", "auction-outbid-latency-mock.txt"), evidence + System.lineSeparator());
        System.out.println("AUCTION_OUTBID_LATENCY " + evidence);
        assertThat(max).isLessThan(2000);
    }

    private List<AuctionNoticeEntity> outbid(AuctionEntity auction) {
        return notices.findAll().stream().filter(row -> auction.getId().equals(row.getAuctionId()))
                .filter(row -> row.getEventType() == AuctionNoticeType.AUCTION_OUTBID).toList();
    }

    private AuctionNoticeEntity onlyNotice(AuctionEntity auction, AuctionNoticeType type) {
        List<AuctionNoticeEntity> rows = notices.findAll().stream()
                .filter(row -> auction.getId().equals(row.getAuctionId()) && row.getEventType() == type).toList();
        assertThat(rows).hasSize(1);
        return rows.get(0);
    }

    private AuctionEntity openAuction(AuctionMode mode, int minutesLeft, int finalPhaseMinutes) {
        LocalDateTime now = LocalDateTime.now();
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy("prof-t11471");
        auction.setMode(mode);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t11471-shield")
                .itemType(ItemType.SHIELD).itemName("Notice shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.setStartsAt(now.minusMinutes(5));
        auction.setEndsAt(now.plusMinutes(minutesLeft));
        auction.setDurationMinutes(minutesLeft + 5);
        if (mode == AuctionMode.VISIBLE) {
            auction.setFinalPhaseMinutes(finalPhaseMinutes);
        }
        auction.setBaseAmount(new BigDecimal("100.00"));
        auction.setMinIncrement(BigDecimal.ONE);
        AuctionEntity saved = auctions.saveAndFlush(auction);
        seeded.add(saved.getId());
        return saved;
    }

    private AuctionBidEntity confirmed(AuctionEntity auction, String student, String amount) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, new BigDecimal(amount));
        bid.setHoldId("hld-" + UUID.randomUUID());
        bid.setStatus(AuctionBidStatus.ACTIVE);
        AuctionBidEntity saved = bids.saveAndFlush(bid);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            List<AuctionBidEntity> all = bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(auction.getOrganizationId(),
                    auction.getId(),
                    AuctionBidStatus.confirmed());
            BigDecimal best = all.stream().map(AuctionBidEntity::getAmount).max(BigDecimal::compareTo).orElseThrow();
            all.forEach(row -> row.setStatus(row.getAmount().compareTo(best) == 0
                    ? AuctionBidStatus.ACTIVE : AuctionBidStatus.OUTBID));
        });
        return bids.findById(saved.getId()).orElseThrow();
    }

    private AuctionBidEntity pendingBid(AuctionEntity auction, String student, String amount) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, new BigDecimal(amount));
        AuctionBidEntity saved = bids.saveAndFlush(bid);
        attempts.saveAndFlush(AuctionBidAttemptEntity.pending(auction.getOrganizationId(), auction.getId(), student, new BigDecimal(amount),
                "key-" + student + "-" + auction.getId(), FINGERPRINT));
        return saved;
    }
}
