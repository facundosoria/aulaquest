package com.utn.socialnotifications.notifications.listener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.service.MarketFanOutService;
import com.utn.socialnotifications.notifications.service.MarketNotificationArchiveService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class MarketEventsListenerTest {

    private ObjectMapper objectMapper;
    private ProcessedEventRepository processedEventRepository;
    private MarketFanOutService fanOutService;
    private MarketNotificationArchiveService archiveService;
    private Acknowledgment acknowledgment;
    private CourseRosterProjector rosterProjector;
    private MarketEventsListener listener;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        processedEventRepository = mock(ProcessedEventRepository.class);
        fanOutService = mock(MarketFanOutService.class);
        archiveService = mock(MarketNotificationArchiveService.class);
        acknowledgment = mock(Acknowledgment.class);
        rosterProjector = mock(CourseRosterProjector.class);
        listener = new MarketEventsListener(new ContractEventReader(objectMapper), processedEventRepository,
                fanOutService, archiveService, new HtmlSanitizer(), null, rosterProjector);
    }

    @Test
    void consumesCatalogOfferPublishedWithPrice() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID student1 = UUID.randomUUID();
        UUID student2 = UUID.randomUUID();
        ObjectNode payload = catalogOfferPayload("offer-123", courseId.toString(), "Remera del equipo");
        payload.put("price", 120);
        when(rosterProjector.activeSnapshot(courseId)).thenReturn(rosterWith(courseId, student1, student2));
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.CATALOG_OFFER_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(
                argThat(list -> new HashSet<>(list).equals(Set.of(student1, student2))),
                eq(new MarketFanOutService.MarketFanOutRequest("Remera del equipo",
                        "Nueva oferta en la tienda del curso. Precio: 120 monedas.",
                        "/marketplace/course/" + courseId, MarketEventsListener.NEW_TRADE_AVAILABLE, "offer-123", null,
                        Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A)));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesAuctionStartedWithEndDate() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        ObjectNode payload = payload(UUID.randomUUID(), List.of(recipientId), true);
        payload.put("ends_at", "2026-10-03T15:45:00Z");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_STARTED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(recipientId),
                new MarketFanOutService.MarketFanOutRequest("Canje de prueba",
                        "Subasta iniciada. Costo: 120 puntos. Finaliza: 03/10/2026 15:45 UTC.",
                        "/marketplace/course/course-101/auctions", MarketEventsListener.AUCTION_START, "offer-123",
                        Instant.parse("2026-10-03T15:45:00Z"),
                        Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsAuctionStartedWithoutEndDate() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = payload(UUID.randomUUID(), List.of(UUID.randomUUID()), true);
        payload.remove("ends_at");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_STARTED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsCatalogOfferWithoutOfferId() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = catalogOfferPayload(null, "course-101", "Remera del equipo");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.CATALOG_OFFER_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void skipsDuplicateEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        when(processedEventRepository.existsById(eventId)).thenReturn(true);
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.CATALOG_OFFER_PUBLISHED, eventId,
                catalogOfferPayload("offer-123", "course-101", "Remera"));

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void handlesMalformedJsonGracefully() {
        listener.onMarketEvent("{ bad-json", acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumes_camel_case_catalog_offer_payload() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        when(rosterProjector.activeSnapshot(courseId)).thenReturn(rosterWith(courseId, recipientId));
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.CATALOG_OFFER_PUBLISHED, eventId,
                camelCatalogOfferPayload("offer-123", courseId.toString(), "Remera del equipo"));

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(recipientId), new MarketFanOutService.MarketFanOutRequest(
                "Remera del equipo", "Nueva oferta en la tienda del curso.",
                "/marketplace/course/" + courseId, MarketEventsListener.NEW_TRADE_AVAILABLE,
                "offer-123", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumes_camel_case_auction_payload() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_STARTED, eventId,
                camelPayload(UUID.randomUUID(), List.of(recipientId), true));

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(recipientId), new MarketFanOutService.MarketFanOutRequest(
                "Canje de prueba", "Subasta iniciada. Costo: 120 puntos. Finaliza: 03/10/2026 15:45 UTC.",
                "/marketplace/course/course-101/auctions", MarketEventsListener.AUCTION_START,
                "offer-123", Instant.parse("2026-10-03T15:45:00Z"),
                Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void blank_payload_is_acknowledged_without_work() {
        listener.onMarketEvent(" ", acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void unsupported_type_or_version_is_acknowledged_without_work() throws Exception {
        EventEnvelope<JsonNode> unsupportedType = envelope("UNKNOWN", UUID.randomUUID(),
                catalogOfferPayload("offer-1", "course-1", "Oferta"));
        EventEnvelope<JsonNode> unsupportedVersion = new EventEnvelope<>(
                UUID.randomUUID(), MarketEventsListener.CATALOG_OFFER_PUBLISHED, 2,
                Instant.parse("2026-10-03T14:10:00Z"), "tema-09-market",
                Organizations.ORG_A,
                catalogOfferPayload("offer-1", "course-1", "Oferta"));

        listener.onMarketEvent(objectMapper.writeValueAsString(unsupportedType), acknowledgment);
        listener.onMarketEvent(objectMapper.writeValueAsString(unsupportedVersion), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment, org.mockito.Mockito.times(2)).acknowledge();
    }

    @Test
    void null_envelope_or_missing_version_is_acknowledged_without_work() throws Exception {
        String missingVersion = objectMapper.writeValueAsString(envelope(
                        MarketEventsListener.CATALOG_OFFER_PUBLISHED, UUID.randomUUID(),
                        catalogOfferPayload("offer-1", "course-1", "Oferta")))
                .replace("\"eventVersion\":1,", "");

        listener.onMarketEvent("null", acknowledgment);
        listener.onMarketEvent(missingVersion, acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment, org.mockito.Mockito.times(2)).acknowledge();
    }

    @Test
    void archivesClosedAuctionByTradeItemId() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("trade_item_id", "auction-123");
        payload.put("course_id", "course-101");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_CLOSED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(archiveService).archiveAuctionByTradeItemId("auction-123", Organizations.ORG_A);
        verifyNoFanOut();
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void closedAuctionWithoutOrganizationIsRejectedForRetry() throws Exception {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("trade_item_id", "auction-123");
        String json = objectMapper.writeValueAsString(
                unscopedEnvelope(MarketEventsListener.AUCTION_CLOSED, UUID.randomUUID(), payload));

        org.junit.jupiter.api.Assertions.assertThrows(
                com.utn.socialnotifications.common.security.MissingEventOrganizationException.class,
                () -> listener.onMarketEvent(json, acknowledgment));

        verify(archiveService, never()).archiveAuctionByTradeItemId(any(String.class), any(UUID.class));
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void dropsClosedAuctionWithoutTradeItemId() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("course_id", "course-101");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_CLOSED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(archiveService, never()).archiveAuctionByTradeItemId(any(String.class), any(UUID.class));
        verifyNoFanOut();
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void archives_camel_case_closed_auction_by_trade_item_id() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("tradeItemId", "auction-123");
        payload.put("courseId", "course-101");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_CLOSED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(archiveService).archiveAuctionByTradeItemId("auction-123", Organizations.ORG_A);
        verifyNoFanOut();
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void events_without_id_are_processed_but_not_marked() throws Exception {
        UUID courseId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        when(rosterProjector.activeSnapshot(courseId)).thenReturn(rosterWith(courseId, student));
        ObjectNode trade = catalogOfferPayload("offer-123", courseId.toString(), "Remera");
        ObjectNode auction = objectMapper.createObjectNode().put("trade_item_id", "auction-123");

        listener.onMarketEvent(objectMapper.writeValueAsString(
                envelope(MarketEventsListener.CATALOG_OFFER_PUBLISHED, null, trade)), acknowledgment);
        listener.onMarketEvent(objectMapper.writeValueAsString(
                envelope(MarketEventsListener.AUCTION_CANCELLED, null, auction)), acknowledgment);

        verify(fanOutService).fanOut(anyList(), any(MarketFanOutService.MarketFanOutRequest.class));
        verify(archiveService).archiveAuctionByTradeItemId("auction-123", Organizations.ORG_A);
        verify(processedEventRepository, never()).save(any(ProcessedEvent.class));
        verify(acknowledgment, org.mockito.Mockito.times(2)).acknowledge();
    }

    @Test
    void closed_auction_without_payload_is_marked_processed() throws Exception {
        UUID eventId = UUID.randomUUID();
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_CANCELLED, eventId, null);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(archiveService, never()).archiveAuctionByTradeItemId(any(String.class), any(UUID.class));
        verifyNoFanOut();
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void invalid_auction_end_date_is_dropped() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = payload(UUID.randomUUID(), List.of(UUID.randomUUID()), true);
        payload.put("ends_at", "tomorrow");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_STARTED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void empty_course_roster_still_marks_the_catalog_offer_processed() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        when(rosterProjector.activeSnapshot(courseId)).thenReturn(rosterWith(courseId));
        ObjectNode payload = catalogOfferPayload("offer-123", courseId.toString(), "Remera");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.CATALOG_OFFER_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(), new MarketFanOutService.MarketFanOutRequest(
                "", "", "/marketplace/course/" + courseId, MarketEventsListener.NEW_TRADE_AVAILABLE,
                "offer-123", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsCatalogOfferWithInvalidCourseId() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = catalogOfferPayload("offer-123", "not-a-uuid", "Remera");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.CATALOG_OFFER_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void sanitized_blank_title_uses_default_title() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        when(rosterProjector.activeSnapshot(courseId)).thenReturn(rosterWith(courseId, recipientId));
        ObjectNode payload = catalogOfferPayload("offer-123", courseId.toString(), "<script>alert(1)</script>");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.CATALOG_OFFER_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(recipientId), new MarketFanOutService.MarketFanOutRequest(
                "Nueva oferta", "Nueva oferta en la tienda del curso.",
                "/marketplace/course/" + courseId, MarketEventsListener.NEW_TRADE_AVAILABLE,
                "offer-123", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
    }

    @Test
    void consumesAuctionOpenedWithMarketPayload() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        ObjectNode payload = marketAuctionPayload("auction-456", "course-101", "Subasta de Remera",
                List.of(recipientId), "2026-10-03T18:00:00Z");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_OPENED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(recipientId),
                new MarketFanOutService.MarketFanOutRequest("Subasta de Remera",
                        "Subasta iniciada. Finaliza: 03/10/2026 18:00 UTC.",
                        "/marketplace/course/course-101/auctions", MarketEventsListener.AUCTION_START, "auction-456",
                        Instant.parse("2026-10-03T18:00:00Z"),
                        Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesAuctionOutbidWithMarketPayload() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID outbidStudent = UUID.randomUUID();
        ObjectNode payload = marketAuctionPayload("auction-456", "course-101", "Subasta de Remera",
                List.of(outbidStudent), "2026-10-03T18:00:00Z");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_OUTBID, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(outbidStudent),
                new MarketFanOutService.MarketFanOutRequest("Subasta de Remera",
                        "Tu puja ha sido superada. Finaliza: 03/10/2026 18:00 UTC.",
                        "/marketplace/course/course-101/auctions", MarketEventsListener.AUCTION_OUTBID, "auction-456",
                        Instant.parse("2026-10-03T18:00:00Z"),
                        Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesAuctionOutbidWithoutEndDate() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID outbidStudent = UUID.randomUUID();
        ObjectNode payload = marketAuctionPayload("auction-456", "course-101", "Subasta de Remera",
                List.of(outbidStudent), null);
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_OUTBID, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(outbidStudent),
                new MarketFanOutService.MarketFanOutRequest("Subasta de Remera",
                        "Tu puja ha sido superada.",
                        "/marketplace/course/course-101/auctions", MarketEventsListener.AUCTION_OUTBID, "auction-456",
                        null,
                        Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void archivesClosedAuctionByAuctionId() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("auction_id", "auction-789");
        payload.put("course_id", "course-101");
        payload.put("outcome", "CLOSED");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_CLOSED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(archiveService).archiveAuctionByTradeItemId("auction-789", Organizations.ORG_A);
        verifyNoFanOut();
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void archivesCancelledAuctionByAuctionId() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("auction_id", "auction-789");
        payload.put("course_id", "course-101");
        payload.put("outcome", "CANCELLED");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_CANCELLED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(archiveService).archiveAuctionByTradeItemId("auction-789", Organizations.ORG_A);
        verifyNoFanOut();
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCamelCaseMarketAuctionPayload() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        ObjectNode payload = camelMarketAuctionPayload("auction-456", "course-101", "Subasta de Remera",
                List.of(recipientId), "2026-10-03T18:00:00Z");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_OPENED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(recipientId),
                new MarketFanOutService.MarketFanOutRequest("Subasta de Remera",
                        "Subasta iniciada. Finaliza: 03/10/2026 18:00 UTC.",
                        "/marketplace/course/course-101/auctions", MarketEventsListener.AUCTION_START, "auction-456",
                        Instant.parse("2026-10-03T18:00:00Z"),
                        Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsAuctionOpenedWithoutEndDate() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = marketAuctionPayload("auction-456", "course-101", "Subasta de Remera",
                List.of(UUID.randomUUID()), null);
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_OPENED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsAuctionOpenedWithoutAuctionIdOrTradeItemId() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = marketAuctionPayload("auction-456", "course-101", "Subasta de Remera",
                List.of(UUID.randomUUID()), "2026-10-03T18:00:00Z");
        payload.remove("auction_id");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.AUCTION_OPENED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCollectiveGoalPublishedWithBenefitTitle() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID student1 = UUID.randomUUID();
        UUID student2 = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta de Remeras",
                List.of(student1, student2));
        payload.put("benefit_title", "Remera del curso");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student1, student2),
                new MarketFanOutService.MarketFanOutRequest(
                        "Meta de Remeras",
                        "Nueva meta colectiva disponible. Beneficio: Remera del curso.",
                        "/marketplace/course/course-101",
                        MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED,
                        "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCollectiveGoalPublishedWithoutBenefitTitle() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta Grupal", List.of(student));
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest(
                        "Meta Grupal",
                        "Nueva meta colectiva disponible en el curso.",
                        "/marketplace/course/course-101",
                        MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED,
                        "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCollectiveGoalClosingSoon() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta Urgente", List.of(student));
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_CLOSING_SOON, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest(
                        "Meta Urgente",
                        "La meta colectiva cierra en menos de 24 horas.",
                        "/marketplace/course/course-101",
                        MarketEventsListener.COLLECTIVE_GOAL_CLOSING_SOON,
                        "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCollectiveGoalFundedWithBenefitTitle() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta Exitosa", List.of(student));
        payload.put("benefit_title", "Gorra del equipo");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_FUNDED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest(
                        "Meta Exitosa",
                        "¡La meta fue alcanzada! Beneficio: Gorra del equipo.",
                        "/marketplace/course/course-101",
                        MarketEventsListener.COLLECTIVE_GOAL_FUNDED,
                        "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCollectiveGoalFundedWithoutBenefitTitle() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta Exitosa", List.of(student));
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_FUNDED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest(
                        "Meta Exitosa",
                        "¡La meta fue alcanzada! Se cobraron tus aportes.",
                        "/marketplace/course/course-101",
                        MarketEventsListener.COLLECTIVE_GOAL_FUNDED,
                        "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCollectiveGoalFailedWithRefund() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta Fallida", List.of(student));
        payload.put("coins_outcome", "REFUNDED");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_FAILED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest(
                        "Meta Fallida",
                        "La meta no llegó al objetivo. Tus aportes fueron reintegrados.",
                        "/marketplace/course/course-101",
                        MarketEventsListener.COLLECTIVE_GOAL_FAILED,
                        "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCollectiveGoalFailedWithForfeiture() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta Fallida", List.of(student));
        payload.put("coins_outcome", "FORFEITED");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_FAILED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest(
                        "Meta Fallida",
                        "La meta no llegó al objetivo.",
                        "/marketplace/course/course-101",
                        MarketEventsListener.COLLECTIVE_GOAL_FAILED,
                        "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCollectiveGoalCancelledByCourseArchiving() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta Cancelada", List.of(student));
        payload.put("cancel_reason", "COURSE_ARCHIVED");
        payload.put("coins_outcome", "REFUNDED");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_CANCELLED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest(
                        "Meta Cancelada",
                        "La meta fue cancelada porque el curso fue archivado. Tus aportes fueron reintegrados.",
                        "/marketplace/course/course-101",
                        MarketEventsListener.COLLECTIVE_GOAL_CANCELLED,
                        "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCollectiveGoalCancelledByProfessor() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta Cancelada", List.of(student));
        payload.put("cancel_reason", "PROFESSOR");
        payload.put("coins_outcome", "REFUNDED");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_CANCELLED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest(
                        "Meta Cancelada",
                        "La meta colectiva fue cancelada. Tus aportes fueron reintegrados.",
                        "/marketplace/course/course-101",
                        MarketEventsListener.COLLECTIVE_GOAL_CANCELLED,
                        "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCatalogOfferPublishedWithoutPrice() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        when(rosterProjector.activeSnapshot(courseId)).thenReturn(rosterWith(courseId, student));
        ObjectNode payload = catalogOfferPayload("offer-456", courseId.toString(), "Gorra del equipo");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.CATALOG_OFFER_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest("Gorra del equipo",
                        "Nueva oferta en la tienda del curso.",
                        "/marketplace/course/" + courseId, MarketEventsListener.NEW_TRADE_AVAILABLE, "offer-456", null,
                        Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void consumesCatalogOfferReactivated() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        when(rosterProjector.activeSnapshot(courseId)).thenReturn(rosterWith(courseId, student));
        ObjectNode payload = catalogOfferPayload("offer-789", courseId.toString(), "Llavero edición limitada");
        payload.put("price", 50);
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.CATALOG_OFFER_REACTIVATED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(student),
                new MarketFanOutService.MarketFanOutRequest("Llavero edición limitada",
                        "Nueva oferta en la tienda del curso. Precio: 50 monedas.",
                        "/marketplace/course/" + courseId, MarketEventsListener.NEW_TRADE_AVAILABLE, "offer-789", null,
                        Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsTradeItemPublishedAsRetiredEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = payload(UUID.randomUUID(), List.of(UUID.randomUUID()), false);
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.TRADE_ITEM_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsCollectiveGoalWithoutGoalId() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = goalPayload(null, "course-101", "Meta sin ID", List.of(UUID.randomUUID()));
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsCollectiveGoalWithoutCourseId() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta sin Curso", List.of(UUID.randomUUID()));
        payload.remove("course_id");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void dropsCollectiveGoalWithoutTitle() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Título", List.of(UUID.randomUUID()));
        payload.remove("title");
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verifyNoFanOut();
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void empty_goal_recipients_still_mark_the_event_processed() throws Exception {
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = goalPayload("goal-abc", "course-101", "Meta Test", List.of());
        EventEnvelope<JsonNode> envelope = envelope(MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED, eventId, payload);

        listener.onMarketEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(fanOutService).fanOut(List.of(), new MarketFanOutService.MarketFanOutRequest(
                "", "", "/marketplace/course/course-101", MarketEventsListener.COLLECTIVE_GOAL_PUBLISHED,
                "goal-abc", null, Instant.parse("2026-10-03T14:10:00Z"), Organizations.ORG_A));
        verify(processedEventRepository).save(any(ProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    private void verifyNoFanOut() {
        verify(fanOutService, never()).fanOut(anyList(), any(MarketFanOutService.MarketFanOutRequest.class));
    }

    private EventEnvelope<JsonNode> envelope(final String eventType, final UUID eventId, final JsonNode payload) {
        return new EventEnvelope<>(
                eventId,
                eventType,
                1,
                Instant.parse("2026-10-03T14:10:00Z"),
                "tema-09-market",
                Organizations.ORG_A,
                payload
        );
    }

    private EventEnvelope<JsonNode> unscopedEnvelope(final String eventType, final UUID eventId,
                                                     final JsonNode payload) {
        return new EventEnvelope<>(eventId, eventType, 1, Instant.parse("2026-10-03T14:10:00Z"),
                "tema-09-market", payload);
    }

    private ObjectNode marketAuctionPayload(final String auctionId, final String courseId, final String itemName,
                                            final List<UUID> recipients, final String endsAt) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("auction_id", auctionId);
        payload.put("course_id", courseId);
        payload.put("item_name", itemName);
        payload.put("starts_at", "2026-10-03T14:00:00Z");
        if (endsAt != null) {
            payload.put("ends_at", endsAt);
        }
        payload.put("outcome", "ACTIVE");
        ArrayNode ids = payload.putArray("recipient_user_ids");
        recipients.forEach(id -> ids.add(id.toString()));
        return payload;
    }

    private ObjectNode camelMarketAuctionPayload(final String auctionId, final String courseId, final String itemName,
                                                 final List<UUID> recipients, final String endsAt) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("auctionId", auctionId);
        payload.put("courseId", courseId);
        payload.put("itemName", itemName);
        payload.put("startsAt", "2026-10-03T14:00:00Z");
        if (endsAt != null) {
            payload.put("endsAt", endsAt);
        }
        payload.put("outcome", "ACTIVE");
        ArrayNode ids = payload.putArray("recipientUserIds");
        recipients.forEach(id -> ids.add(id.toString()));
        return payload;
    }

    private ObjectNode payload(final UUID publisherId, final List<UUID> recipients, final boolean auction) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("trade_item_id", "offer-123");
        payload.put("course_id", "course-101");
        payload.put("title", "Canje de prueba");
        payload.put("cost_points", "120");
        payload.put("publisher_id", publisherId.toString());
        ArrayNode ids = payload.putArray("student_user_ids");
        recipients.forEach(id -> ids.add(id.toString()));
        if (auction) {
            payload.put("ends_at", "2026-10-03T15:45:00Z");
        }
        return payload;
    }

    private ObjectNode camelPayload(final UUID publisherId, final List<UUID> recipients, final boolean auction) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("tradeItemId", "offer-123");
        payload.put("courseId", "course-101");
        payload.put("title", "Canje de prueba");
        payload.put("costPoints", "120");
        payload.put("publisherId", publisherId.toString());
        ArrayNode ids = payload.putArray("studentUserIds");
        recipients.forEach(id -> ids.add(id.toString()));
        if (auction) {
            payload.put("endsAt", "2026-10-03T15:45:00Z");
        }
        return payload;
    }

    private ObjectNode goalPayload(final String goalId, final String courseId, final String title,
                                   final List<UUID> recipients) {
        ObjectNode payload = objectMapper.createObjectNode();
        if (goalId != null) {
            payload.put("goal_id", goalId);
        }
        payload.put("course_id", courseId);
        payload.put("title", title);
        ArrayNode ids = payload.putArray("recipient_user_ids");
        recipients.forEach(id -> ids.add(id.toString()));
        return payload;
    }

    private ObjectNode catalogOfferPayload(final String offerId, final String courseId, final String offerName) {
        ObjectNode payload = objectMapper.createObjectNode();
        if (offerId != null) {
            payload.put("offer_id", offerId);
        }
        payload.put("course_id", courseId);
        payload.put("offer_name", offerName);
        return payload;
    }

    private ObjectNode camelCatalogOfferPayload(final String offerId, final String courseId, final String offerName) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("offerId", offerId);
        payload.put("courseId", courseId);
        payload.put("offerName", offerName);
        return payload;
    }

    private CourseSnapshot rosterWith(final UUID courseId, final UUID... students) {
        return new CourseSnapshot(courseId, CoursePhase.ACTIVE, Set.of(students), Set.of());
    }
}
