package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.AuctionNoticeEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.AuctionNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionNoticeEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionClosedOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionNoticeRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * US-8395 / Task-11471: the notice publisher records each business fact once,
 * with a stable event id, only from a confirmed change, and never leaks bid
 * data.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Task-11471: avisos de subasta por outbox")
class AuctionNoticePublisherImplTest {

    private static final String COURSE = "COURSE_11471";
    private static final Instant NOW = Instant.parse("2026-10-24T12:00:00Z");

    @Mock private AuctionNoticeRepository notices;
    @Mock private AuctionNoticeEventPublisher eventPublisher;
    @Mock private AuctionBidRepository bids;
    @Mock private AuctionBidExclusionRepository exclusions;
    @Mock private AuctionSettlementStepRepository steps;
    @Mock private AuctionWinnerResolutionRepository resolutions;

    private AuctionNoticePublisherImpl publisher;
    private final List<AuctionNoticeEntity> saved = new ArrayList<>();
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @BeforeEach
    void setUp() {
        MessagingProperties properties = new MessagingProperties();
        publisher = new AuctionNoticePublisherImpl(notices, eventPublisher, bids, exclusions, steps, resolutions,
                properties, Clock.fixed(NOW, ZoneOffset.UTC));
        when(notices.saveAndFlush(any())).thenAnswer(invocation -> {
            AuctionNoticeEntity row = invocation.getArgument(0);
            row.setId((long) saved.size() + 1);
            saved.add(row);
            return row;
        });
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(any(), any(), anyString()))
                .thenReturn(Optional.empty());
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    @DisplayName("El event_id es estable: el mismo hecho da el mismo UUID en cualquier instancia o reinicio")
    void eventId_isDerivedFromTheBusinessFact() {
        UUID auctionId = UUID.fromString("7d3c5c4e-8a3b-4c1f-9a51-0f4f3b8d2a10");
        String outbid = AuctionNoticePublisherImpl.dedupeKeyOf(AuctionNoticeType.AUCTION_OUTBID, auctionId, 42L);

        assertThat(outbid).isEqualTo("AUCTION_OUTBID:7d3c5c4e-8a3b-4c1f-9a51-0f4f3b8d2a10:42");
        assertThat(AuctionNoticePublisherImpl.eventIdOf(outbid))
                .isEqualTo(AuctionNoticePublisherImpl.eventIdOf(new String(outbid.toCharArray())))
                .isNotEqualTo(AuctionNoticePublisherImpl.eventIdOf(
                        AuctionNoticePublisherImpl.dedupeKeyOf(AuctionNoticeType.AUCTION_OUTBID, auctionId, 43L)))
                .isNotEqualTo(AuctionNoticePublisherImpl.eventIdOf(
                        AuctionNoticePublisherImpl.dedupeKeyOf(AuctionNoticeType.AUCTION_CLOSED, auctionId, null)));
        assertThat(AuctionNoticePublisherImpl.eventIdOf(outbid).version()).isEqualTo(3);
    }

    @Test
    @DisplayName("Sin transacción activa no escribe nada: el aviso solo existe junto al cambio confirmado")
    void withoutTransaction_isRejected() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        AuctionEntity auction = auction(AuctionStatus.OPEN);

        assertThatThrownBy(() -> publisher.opened(auction)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> publisher.outbid(auction, List.of(bid(auction, "a", AuctionBidStatus.OUTBID)), 1L))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> publisher.closed(auction)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> publisher.cancelled(auction, AuctionCancelCause.STAFF))
                .isInstanceOf(IllegalStateException.class);
        verify(notices, never()).saveAndFlush(any());
        verify(eventPublisher, never()).publish(anyString(), any(), anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("Superado: una fila AUCTION_OUTBID por revisión, clave course_id, solo los desplazados y sin montos")
    void outbid_publishesOneNoticeToTheDisplacedBidders() throws Exception {
        AuctionEntity auction = auction(AuctionStatus.OPEN);
        List<AuctionBidEntity> displaced = List.of(bid(auction, "student-b", AuctionBidStatus.OUTBID),
                bid(auction, "student-a", AuctionBidStatus.OUTBID));

        publisher.outbid(auction, displaced, 77L);

        EventEnvelope<?> envelope = published(1).get(0);
        String key = "AUCTION_OUTBID:" + auction.getId() + ":77";
        assertThat(envelope.eventId()).isEqualTo(AuctionNoticePublisherImpl.eventIdOf(key));
        assertThat(envelope.eventType()).isEqualTo("AUCTION_OUTBID");
        assertThat(saved).singleElement().satisfies(row -> {
            assertThat(row.getDedupeKey()).isEqualTo(key);
            assertThat(row.getStatus()).isEqualTo(AuctionNoticeStatus.DISPATCHED);
            assertThat(row.getDispatchedAt()).isEqualTo(NOW);
        });
        verify(eventPublisher).publish(eq("market.events"), any(), eq(1L), eq(COURSE), any());
        JsonNode payload = mapper.valueToTree(envelope).path("payload");
        assertThat(payload.path("recipient_user_ids")).extracting(JsonNode::asText)
                .containsExactly("student-a", "student-b");
        assertThat(fieldNames(payload)).containsExactly("auction_id", "course_id", "item_name", "ends_at",
                "recipient_user_ids");
    }

    @Test
    @DisplayName("Reintento: si el hecho ya fue anunciado no escribe una segunda fila ni otro outbox")
    void outbid_replayed_writesNothing() {
        AuctionEntity auction = auction(AuctionStatus.OPEN);
        when(notices.existsByDedupeKey("AUCTION_OUTBID:" + auction.getId() + ":5")).thenReturn(true);

        publisher.outbid(auction, List.of(bid(auction, "student-a", AuctionBidStatus.OUTBID)), 5L);

        verify(notices, never()).saveAndFlush(any());
        verify(eventPublisher, never()).publish(anyString(), any(), anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("Un líder pendiente o una puja que sigue liderando no generan aviso de superado")
    void outbid_withoutDisplacedConfirmedBids_writesNothing() {
        AuctionEntity auction = auction(AuctionStatus.OPEN);

        publisher.outbid(auction, List.of(), 1L);
        publisher.outbid(auction, List.of(bid(auction, "student-a", AuctionBidStatus.ACTIVE),
                bid(auction, "student-b", AuctionBidStatus.HOLD_REQUESTED)), 2L);

        verify(notices, never()).saveAndFlush(any());
        verify(eventPublisher, never()).publish(anyString(), any(), anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("Apertura: queda PENDING para resolver los alumnos del curso, sin outbox todavía")
    void opened_recordsAPendingNotice() {
        AuctionEntity auction = auction(AuctionStatus.OPEN);

        publisher.opened(auction);
        publisher.opened(auction(AuctionStatus.SCHEDULED));

        assertThat(saved).singleElement().satisfies(row -> {
            assertThat(row.getEventType()).isEqualTo(AuctionNoticeType.AUCTION_OPENED);
            assertThat(row.getStatus()).isEqualTo(AuctionNoticeStatus.PENDING);
            assertThat(row.getEventId()).isEqualTo(AuctionNoticePublisherImpl.eventIdOf(
                    "AUCTION_OPENED:" + auction.getId()));
        });
        verify(eventPublisher, never()).publish(anyString(), any(), anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("No anuncia CLOSED mientras cobro, entrega o liberaciones sigan pendientes")
    void closed_withPendingSettlement_writesNothing() {
        AuctionEntity closed = auction(AuctionStatus.CLOSED);
        when(steps.existsUnsettled(any(), eq(closed.getId()), eq(java.util.EnumSet.allOf(
                ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.class)),
                eq(AuctionSettlementStepStatus.CONFIRMED)))
                .thenReturn(true);

        publisher.closed(closed);
        for (AuctionStatus settling : List.of(AuctionStatus.EVALUATING_WINNER, AuctionStatus.CONFIRMING_LEDGER,
                AuctionStatus.CREDITING_ITEM, AuctionStatus.RELEASING_LOSERS, AuctionStatus.FAILED_SETTLEMENT)) {
            publisher.closed(auction(settling));
        }

        verify(notices, never()).saveAndFlush(any());
        verify(eventPublisher, never()).publish(anyString(), any(), anyLong(), anyString(), any());
    }

    @Test
    @DisplayName("CLOSED con todos los pasos confirmados: SOLD con ganador y participantes, sin montos")
    void closed_settled_announcesTheSale() {
        AuctionEntity closed = auction(AuctionStatus.CLOSED);
        AuctionBidEntity winner = bid(closed, "student-w", AuctionBidStatus.WINNING);
        ReflectionTestUtils.setField(winner, "id", 9L);
        when(steps.existsUnsettled(any(), eq(closed.getId()), eq(java.util.EnumSet.allOf(
                ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.class)),
                eq(AuctionSettlementStepStatus.CONFIRMED)))
                .thenReturn(false);
        when(resolutions.findByOrganizationIdAndAuctionId(ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A,
                closed.getId())).thenReturn(Optional.of(AuctionWinnerResolutionEntity.direct(
                closed.getOrganizationId(), closed.getId(), 9L, new BigDecimal("150.00"), LocalDateTime.of(2026, 10, 24, 11, 0))));
        when(bids.findById(9L)).thenReturn(Optional.of(winner));
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(any(), eq(closed.getId()), any()))
                .thenReturn(List.of(
                winner, bid(closed, "student-l", AuctionBidStatus.RELEASED)));

        publisher.closed(closed);

        JsonNode payload = mapper.valueToTree(published(1).get(0)).path("payload");
        assertThat(payload.path("outcome").asText()).isEqualTo(AuctionClosedOutcome.SOLD.name());
        assertThat(payload.path("winner_user_id").asText()).isEqualTo("student-w");
        assertThat(payload.path("recipient_user_ids")).extracting(JsonNode::asText)
                .containsExactly("student-l", "student-w");
        assertThat(fieldNames(payload)).doesNotContain("final_amount", "amount", "top_amount", "hold_id");
    }

    @Test
    @DisplayName("Re-bid permitido: quien retiró y no volvió no recibe el aviso de cierre")
    void closed_withAWithdrawnOnlyStudent_doesNotNoticeThem() {
        AuctionEntity closed = settledAuction();
        AuctionBidEntity winner = bid(closed, "student-w", AuctionBidStatus.WINNING);
        withSettledBids(closed, winner, withdrawn(closed, "student-x"));

        publisher.closed(closed);

        assertThat(recipients()).containsExactly("student-w");
    }

    @Test
    @DisplayName("Re-bid permitido: quien retiró y volvió a ofertar recibe exactamente un aviso")
    void closed_withAWithdrawnAndReEnteredStudent_noticesThemOnce() {
        AuctionEntity closed = settledAuction();
        AuctionBidEntity winner = bid(closed, "student-w", AuctionBidStatus.WINNING);
        AuctionBidEntity reEntry = AuctionBidEntity.reenter(closed, "student-r", new BigDecimal("90.00"));
        reEntry.setStatus(AuctionBidStatus.RELEASED);
        withSettledBids(closed, winner, withdrawn(closed, "student-r"), reEntry);

        publisher.closed(closed);

        assertThat(recipients()).containsExactly("student-r", "student-w");
    }

    @Test
    @DisplayName("Sin re-bid: el retirado sigue excluido por su exclusión y el perdedor liberado sigue avisado")
    void closed_withTheFlagOff_keepsTodaysRecipients() {
        AuctionEntity closed = settledAuction();
        AuctionBidEntity winner = bid(closed, "student-w", AuctionBidStatus.WINNING);
        when(exclusions.findByOrganizationIdAndAuctionIdAndStudentId(any(), any(), eq("student-x")))
                .thenReturn(Optional.of(org.mockito.Mockito.mock(
                        ar.edu.utn.frc.tup.p4.entities.AuctionBidExclusionEntity.class)));
        withSettledBids(closed, winner, withdrawn(closed, "student-x"),
                bid(closed, "student-l", AuctionBidStatus.RELEASED));

        publisher.closed(closed);

        assertThat(recipients()).containsExactly("student-l", "student-w");
    }

    private AuctionEntity settledAuction() {
        AuctionEntity closed = auction(AuctionStatus.CLOSED);
        when(steps.existsUnsettled(any(), eq(closed.getId()), eq(java.util.EnumSet.allOf(
                ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType.class)),
                eq(AuctionSettlementStepStatus.CONFIRMED))).thenReturn(false);
        return closed;
    }

    private void withSettledBids(AuctionEntity closed, AuctionBidEntity winner, AuctionBidEntity... others) {
        ReflectionTestUtils.setField(winner, "id", 9L);
        when(resolutions.findByOrganizationIdAndAuctionId(ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A,
                closed.getId())).thenReturn(Optional.of(AuctionWinnerResolutionEntity.direct(
                closed.getOrganizationId(), closed.getId(), 9L, new BigDecimal("150.00"),
                LocalDateTime.of(2026, 10, 24, 11, 0))));
        when(bids.findById(9L)).thenReturn(Optional.of(winner));
        List<AuctionBidEntity> rows = new ArrayList<>(List.of(winner));
        rows.addAll(List.of(others));
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(any(), eq(closed.getId()), any()))
                .thenReturn(rows);
    }

    private static AuctionBidEntity withdrawn(AuctionEntity auction, String student) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, new BigDecimal("80.00"));
        bid.setStatus(AuctionBidStatus.ACTIVE);
        bid.withdraw(LocalDateTime.of(2026, 10, 24, 11, 30));
        bid.setStatus(AuctionBidStatus.RELEASED);
        return bid;
    }

    private List<String> recipients() {
        return java.util.stream.StreamSupport.stream(
                mapper.valueToTree(published(1).get(0)).path("payload").path("recipient_user_ids").spliterator(),
                false).map(JsonNode::asText).toList();
    }

    @Test
    @DisplayName("Desierta: AUCTION_CLOSED con DESERTED, sin consultar la liquidación")
    void closed_deserted_announcesDeserted() {
        AuctionEntity deserted = auction(AuctionStatus.MARKED_DESERTED);

        publisher.closed(deserted);

        JsonNode payload = mapper.valueToTree(published(1).get(0)).path("payload");
        assertThat(payload.path("outcome").asText()).isEqualTo("DESERTED");
        assertThat(payload.has("winner_user_id")).isFalse();
    }

    @Test
    @DisplayName("Cancelación: solo si la subasta llegó a abrir; nunca para borradores o programadas")
    void cancelled_onlyAnnouncesOpenedAuctions() {
        AuctionEntity neverOpened = auction(AuctionStatus.CANCELLED);
        neverOpened.setStartsAt(null);
        AuctionEntity opened = auction(AuctionStatus.CANCELLED);
        when(bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(any(), eq(opened.getId()), any()))
                .thenReturn(List.of(
                bid(opened, "student-a", AuctionBidStatus.ACTIVE)));

        publisher.cancelled(neverOpened, AuctionCancelCause.STAFF);
        publisher.cancelled(opened, AuctionCancelCause.COURSE_ARCHIVED);

        JsonNode payload = mapper.valueToTree(published(1).get(0)).path("payload");
        assertThat(payload.path("cancel_cause").asText()).isEqualTo("COURSE_ARCHIVED");
        assertThat(payload.path("recipient_user_ids")).extracting(JsonNode::asText).containsExactly("student-a");
    }

    private List<EventEnvelope<?>> published(int times) {
        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<EventEnvelope<?>> captor = (ArgumentCaptor) ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher, org.mockito.Mockito.times(times)).publish(anyString(), any(), anyLong(),
                anyString(), captor.capture());
        assertThat(captor.getValue().payload()).isInstanceOf(AuctionNoticePayloadDto.class);
        return captor.getAllValues();
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static AuctionEntity auction(AuctionStatus status) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", UUID.randomUUID());
        auction.setOrganizationId(ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A);
        auction.setCourseId(COURSE);
        auction.setCreatedBy("prof-1");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(status);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("shield").itemType(ItemType.SHIELD)
                .itemName("Shield").charges(2).applicableChallenges(ChallengeApplicability.ALL).build());
        auction.setStartsAt(LocalDateTime.of(2026, 10, 24, 10, 0));
        auction.setEndsAt(LocalDateTime.of(2026, 10, 24, 14, 0));
        return auction;
    }

    private static AuctionBidEntity bid(AuctionEntity auction, String student, AuctionBidStatus status) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, student, new BigDecimal("120.00"));
        bid.setStatus(status);
        return bid;
    }
}
