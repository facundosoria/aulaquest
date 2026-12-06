package com.utn.socialnotifications.notifications.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.common.text.TargetUrlNormalizer;
import com.utn.socialnotifications.common.text.TextLimiter;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.service.MarketFanOutService;
import com.utn.socialnotifications.notifications.service.MarketNotificationArchiveService;
import com.utn.socialnotifications.notifications.service.NotificationRecipientResolver;
import com.utn.socialnotifications.shared.kafka.ContractEnvelope;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.shared.kafka.ContractPayload;
import com.utn.socialnotifications.shared.kafka.FieldAliases;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Consumes marketplace events and fans them out as per-user bell notifications. */
@Component
@Profile("kafka")
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class MarketEventsListener {

    /** Trade item publication event. */
    public static final String TRADE_ITEM_PUBLISHED = "TRADE_ITEM_PUBLISHED";

    /** Auction start event. */
    public static final String AUCTION_STARTED = "AUCTION_STARTED";

    /** Auction opened event (emitted by market microservice). */
    public static final String AUCTION_OPENED = "AUCTION_OPENED";

    /** Auction outbid event (emitted by market microservice). */
    public static final String AUCTION_OUTBID = "AUCTION_OUTBID";

    /** Auction close event. */
    public static final String AUCTION_CLOSED = "AUCTION_CLOSED";

    /** Auction cancellation event. */
    public static final String AUCTION_CANCELLED = "AUCTION_CANCELLED";

    /** Collective goal publication event. */
    public static final String COLLECTIVE_GOAL_PUBLISHED = "COLLECTIVE_GOAL_PUBLISHED";

    /** Collective goal closing-soon warning event. */
    public static final String COLLECTIVE_GOAL_CLOSING_SOON = "COLLECTIVE_GOAL_CLOSING_SOON";

    /** Collective goal funded event (target reached, contributions collected). */
    public static final String COLLECTIVE_GOAL_FUNDED = "COLLECTIVE_GOAL_FUNDED";

    /** Collective goal failed event (closed without reaching target). */
    public static final String COLLECTIVE_GOAL_FAILED = "COLLECTIVE_GOAL_FAILED";

    /** Collective goal cancelled event. */
    public static final String COLLECTIVE_GOAL_CANCELLED = "COLLECTIVE_GOAL_CANCELLED";

    /** Catalog offer publication event (replaces TRADE_ITEM_PUBLISHED). */
    public static final String CATALOG_OFFER_PUBLISHED = "CATALOG_OFFER_PUBLISHED";

    /** Catalog offer reactivation event (previously paused offer now active again). */
    public static final String CATALOG_OFFER_REACTIVATED = "CATALOG_OFFER_REACTIVATED";

    /** Persisted type for a new trade item notification. */
    public static final String NEW_TRADE_AVAILABLE = "NEW_TRADE_AVAILABLE";

    /** Persisted type for an auction start notification. */
    public static final String AUCTION_START = "AUCTION_START";

    /** Marketplace event types that produce in-app notifications. */
    private static final Set<String> ALLOWED_TYPES = Set.of(
            AUCTION_STARTED, AUCTION_OPENED, AUCTION_OUTBID,
            AUCTION_CLOSED, AUCTION_CANCELLED,
            COLLECTIVE_GOAL_PUBLISHED, COLLECTIVE_GOAL_CLOSING_SOON, COLLECTIVE_GOAL_FUNDED,
            COLLECTIVE_GOAL_FAILED, COLLECTIVE_GOAL_CANCELLED,
            CATALOG_OFFER_PUBLISHED, CATALOG_OFFER_REACTIVATED);

    /** Envelope version supported by this consumer. */
    private static final int SUPPORTED_VERSION = 1;

    /** Marketplace auction id field. */
    private static final FieldAliases AUCTION_ID = new FieldAliases("auction_id", "auctionId");

    /** Marketplace trade item id field. */
    private static final FieldAliases TRADE_ITEM_ID = new FieldAliases("trade_item_id", "tradeItemId");

    /** Marketplace course id field. */
    private static final FieldAliases COURSE_ID = new FieldAliases("course_id", "courseId");

    /** Marketplace cost field. */
    private static final FieldAliases COST_POINTS = new FieldAliases("cost_points", "costPoints");

    /** Marketplace publisher id field. */
    private static final FieldAliases PUBLISHER_ID = new FieldAliases("publisher_id", "publisherId");

    /** Marketplace recipient list field. */
    private static final FieldAliases STUDENT_USER_IDS = new FieldAliases("student_user_ids", "studentUserIds");

    /** Marketplace recipient user ids field (emitted by market microservice). */
    private static final FieldAliases RECIPIENT_USER_IDS =
            new FieldAliases("recipient_user_ids", "recipientUserIds");

    /** Marketplace auction end field. */
    private static final FieldAliases ENDS_AT = new FieldAliases("ends_at", "endsAt");

    /** Marketplace title field. */
    private static final FieldAliases ITEM_TITLE = new FieldAliases("title");

    /** Marketplace item name field (emitted by market microservice). */
    private static final FieldAliases ITEM_NAME = new FieldAliases("item_name", "itemName");

    /** Collective goal id field. */
    private static final FieldAliases GOAL_ID = new FieldAliases("goal_id", "goalId");

    /** Collective goal benefit title field. */
    private static final FieldAliases BENEFIT_TITLE = new FieldAliases("benefit_title", "benefitTitle");

    /** Collective goal coins outcome field (REFUNDED | FORFEITED). */
    private static final FieldAliases COINS_OUTCOME = new FieldAliases("coins_outcome", "coinsOutcome");

    /** Collective goal cancel reason field (PROFESSOR | COURSE_ARCHIVED). */
    private static final FieldAliases CANCEL_REASON = new FieldAliases("cancel_reason", "cancelReason");

    /** Catalog offer id field. */
    private static final FieldAliases OFFER_ID = new FieldAliases("offer_id", "offerId");

    /** Catalog offer name field. */
    private static final FieldAliases OFFER_NAME = new FieldAliases("offer_name", "offerName");

    /** Catalog offer price field (in coins). */
    private static final FieldAliases OFFER_PRICE = new FieldAliases("price");

    /** Class logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(MarketEventsListener.class);

    /** Dedicated consumer group ID for marketplace events. */
    public static final String GROUP_ID = "tpi-notifications-market-events";

    /** Fallback title used when sanitizing removes the incoming item title. */
    private static final String DEFAULT_TITLE = "Nuevo item en el mercado";

    /** User-facing UTC date format for auction expiration dates. */
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneOffset.UTC);

    /** Contract reader used to parse plain Kafka string payloads. */
    private final ContractEventReader eventReader;

    /** Idempotency repository. */
    private final ProcessedEventRepository processedEventRepository;

    /** Persists per-recipient marketplace notifications. */
    private final MarketFanOutService fanOutService;

    /** Archives expired or cancelled auction notifications. */
    private final MarketNotificationArchiveService archiveService;

    /** Sanitizes item titles before they are persisted. */
    private final HtmlSanitizer htmlSanitizer;

    /** Verifies the event roster against the organization directory. */
    private final NotificationRecipientResolver recipientResolver;

    /** Resolves enrolled students for catalog offers addressed to the course (DEC-018). */
    private final CourseRosterProjector rosterProjector;

    /**
     * Creates the market events listener (for tests that do not exercise catalog offers).
     *
     * @param reader contract reader used to parse envelopes.
     * @param processedEvents idempotency repository.
     * @param marketFanOutService marketplace fan-out persistence service.
     * @param marketArchiveService marketplace alert archive service.
     * @param sanitizer sanitizer for marketplace titles.
     */
    public MarketEventsListener(final ContractEventReader reader,
                                  final ProcessedEventRepository processedEvents,
                                  final MarketFanOutService marketFanOutService,
                                  final MarketNotificationArchiveService marketArchiveService,
                                  final HtmlSanitizer sanitizer) {
        this(reader, processedEvents, marketFanOutService, marketArchiveService, sanitizer, null, null);
    }

    /**
     * Creates the listener with all dependencies.
     *
     * @param reader contract reader used to parse envelopes.
     * @param processedEvents idempotency repository.
     * @param marketFanOutService marketplace fan-out persistence service.
     * @param marketArchiveService marketplace alert archive service.
     * @param sanitizer sanitizer for marketplace titles.
     * @param recipients resolver that confirms roster membership.
     * @param roster course roster projector for catalog offer recipient resolution.
     */
    @org.springframework.beans.factory.annotation.Autowired
    public MarketEventsListener(final ContractEventReader reader,
                                  final ProcessedEventRepository processedEvents,
                                  final MarketFanOutService marketFanOutService,
                                  final MarketNotificationArchiveService marketArchiveService,
                                  final HtmlSanitizer sanitizer,
                                  final NotificationRecipientResolver recipients,
                                  final CourseRosterProjector roster) {
        this.eventReader = reader;
        this.processedEventRepository = processedEvents;
        this.fanOutService = marketFanOutService;
        this.archiveService = marketArchiveService;
        this.htmlSanitizer = sanitizer;
        this.recipientResolver = recipients;
        this.rosterProjector = roster;
    }

    /**
     * Consumes marketplace domain events from Kafka.
     *
     * @param rawPayload raw Kafka message value.
     * @param acknowledgment manual Kafka acknowledgment.
     */
    @Transactional
    @KafkaListener(
            topics = "${app.kafka.topics.market-events:market.events}",
            groupId = "${app.kafka.consumer.market.events-group:tpi-notifications-market-events}")
    public void onMarketEvent(final String rawPayload, final Acknowledgment acknowledgment) {
        if (rawPayload == null || rawPayload.isBlank()) {
            acknowledgment.acknowledge();
            return;
        }

        final ContractEnvelope envelope;
        try {
            envelope = eventReader.read(rawPayload);
        } catch (JsonProcessingException ex) {
            LOGGER.error("Failed to deserialize market event envelope: {}", rawPayload, ex);
            acknowledgment.acknowledge();
            return;
        }

        if (envelope.eventType() == null || !ALLOWED_TYPES.contains(envelope.eventType())) {
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_VERSION) {
            LOGGER.warn("Unsupported market eventVersion {} for eventId {}. Skipping.",
                    envelope.eventVersion(), envelope.eventId());
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventId() != null && processedEventRepository.existsById(envelope.eventId())) {
            LOGGER.debug("Market event {} was already processed, skipping", envelope.eventId());
            acknowledgment.acknowledge();
            return;
        }

        if (isAuctionArchiveEvent(envelope.eventType())) {
            archiveAuction(envelope);
            if (envelope.eventId() != null) {
                processedEventRepository.save(new ProcessedEvent(envelope.eventId(), Instant.now(), GROUP_ID));
            }
            acknowledgment.acknowledge();
            return;
        }

        final MarketNotificationRequest request = toNotificationRequest(envelope);
        if (request == null) {
            acknowledgment.acknowledge();
            return;
        }

        persistNotifications(request, envelope.timestamp());
        if (envelope.eventId() != null) {
            processedEventRepository.save(new ProcessedEvent(envelope.eventId(), Instant.now(), GROUP_ID));
        }
        acknowledgment.acknowledge();
    }

    private MarketNotificationRequest toNotificationRequest(final ContractEnvelope envelope) {
        final ContractPayload payload = envelope.payload();
        if (payload == null) {
            return missing(envelope, "payload");
        }

        final String eventType = envelope.eventType();

        if (isCollectiveGoalEvent(eventType)) {
            return collectiveGoalRequest(envelope, payload);
        }
        if (isCatalogOfferEvent(eventType)) {
            return catalogOfferRequest(envelope, payload);
        }
        final String tradeItemId = resolveAuctionOrItemId(payload);
        final String courseId = payload.text(COURSE_ID);
        final String rawTitle = resolveRawTitle(payload);
        final String costPoints = payload.text(COST_POINTS);
        final UUID publisherId = payload.uuid(PUBLISHER_ID);

        if (blank(tradeItemId) || blank(courseId) || blank(rawTitle)) {
            return missing(envelope, "auction_id/trade_item_id, course_id or item_name/title");
        }

        final Instant endsAt = auctionEndsAt(envelope, payload);
        if (isAuctionStartEvent(eventType) && endsAt == null) {
            return null;
        }

        final String targetUrl = TargetUrlNormalizer.normalize(targetUrl(eventType, courseId));
        if (targetUrl == null) {
            return missing(envelope, "target_url");
        }

        final Set<UUID> recipients = resolveRecipients(payload);
        if (publisherId != null) {
            recipients.remove(publisherId);
        }
        if (recipients.isEmpty()) {
            LOGGER.debug("Market event {} has no recipients after publisher filtering", envelope.eventId());
            return new MarketNotificationRequest(List.of(), "", "", targetUrl,
                    notificationType(eventType), tradeItemId, endsAt, envelope.organizationId());
        }

        final String title = title(rawTitle);
        return new MarketNotificationRequest(
                List.copyOf(recipients),
                title,
                body(eventType, costPoints, endsAt),
                targetUrl,
                notificationType(eventType),
                tradeItemId,
                endsAt,
                envelope.organizationId()
        );
    }

    private void persistNotifications(final MarketNotificationRequest request, final Instant timestamp) {
        final Instant createdAt = timestamp != null ? timestamp : Instant.now();
        List<UUID> recipients = request.recipients();
        if (recipientResolver != null) {
            recipients = recipientResolver.resolveRecipients(new com.utn.socialnotifications.shared.dto.EventEnvelope<>(
                    null, "MARKET_NOTIFICATION", 1, timestamp, "market", request.organizationId(), null), recipients);
        }
        fanOutService.fanOut(recipients, new MarketFanOutService.MarketFanOutRequest(
                request.title(), request.body(), request.targetUrl(), request.notificationType(),
                request.tradeItemId(), request.auctionEndsAt(), createdAt, request.organizationId()));
    }

    private void archiveAuction(final ContractEnvelope envelope) {
        final ContractPayload payload = envelope.payload();
        if (payload == null) {
            missing(envelope, "payload");
            return;
        }
        final String tradeItemId = resolveAuctionOrItemId(payload);
        if (blank(tradeItemId)) {
            missing(envelope, "auction_id or trade_item_id");
            return;
        }
        archiveService.archiveAuctionByTradeItemId(tradeItemId, EventOrganization.require(envelope.organizationId()));
    }

    private Instant auctionEndsAt(final ContractEnvelope envelope, final ContractPayload payload) {
        if (isAuctionStartEvent(envelope.eventType())) {
            final Instant raw = payload.instant(ENDS_AT);
            if (raw == null) {
                missing(envelope, "ends_at");
                return null;
            }
            return raw;
        }
        if (AUCTION_OUTBID.equals(envelope.eventType())) {
            return payload.instant(ENDS_AT);
        }
        return null;
    }

    private String title(final String rawTitle) {
        return title(rawTitle, DEFAULT_TITLE);
    }

    private String title(final String rawTitle, final String defaultTitle) {
        final String sanitized = htmlSanitizer.stripToPlainText(rawTitle);
        final String result = blank(sanitized) ? defaultTitle : sanitized.strip();
        return TextLimiter.truncate(result, UserNotification.TITLE_LENGTH);
    }

    private String body(final String eventType, final String costPoints, final Instant endsAt) {
        if (AUCTION_OUTBID.equals(eventType)) {
            final String base = endsAt != null
                    ? "Tu puja ha sido superada. Finaliza: " + DATE_FORMATTER.format(endsAt) + " UTC."
                    : "Tu puja ha sido superada.";
            return TextLimiter.truncate(base, UserNotification.BODY_LENGTH);
        }
        final String base;
        if (costPoints != null && !costPoints.isBlank()) {
            base = "Subasta iniciada. Costo: " + costPoints + " puntos. Finaliza: "
                    + DATE_FORMATTER.format(endsAt) + " UTC.";
        } else {
            base = "Subasta iniciada. Finaliza: " + DATE_FORMATTER.format(endsAt) + " UTC.";
        }
        return TextLimiter.truncate(base, UserNotification.BODY_LENGTH);
    }

    private String targetUrl(final String eventType, final String courseId) {
        final String courseUrl = "/marketplace/course/" + courseId.strip();
        return isAuctionNoticeEvent(eventType) ? courseUrl + "/auctions" : courseUrl;
    }

    private String notificationType(final String eventType) {
        if (AUCTION_OUTBID.equals(eventType)) {
            return AUCTION_OUTBID;
        }
        return isAuctionStartEvent(eventType) ? AUCTION_START : NEW_TRADE_AVAILABLE;
    }

    private boolean isAuctionStartEvent(final String eventType) {
        return AUCTION_STARTED.equals(eventType) || AUCTION_OPENED.equals(eventType);
    }

    private boolean isAuctionNoticeEvent(final String eventType) {
        return isAuctionStartEvent(eventType) || AUCTION_OUTBID.equals(eventType);
    }

    private String resolveAuctionOrItemId(final ContractPayload payload) {
        final String auctionId = payload.text(AUCTION_ID);
        return blank(auctionId) ? payload.text(TRADE_ITEM_ID) : auctionId;
    }

    private String resolveRawTitle(final ContractPayload payload) {
        final String itemName = payload.text(ITEM_NAME);
        return blank(itemName) ? payload.text(ITEM_TITLE) : itemName;
    }

    private Set<UUID> resolveRecipients(final ContractPayload payload) {
        final Set<UUID> recipients = payload.uuidSet(RECIPIENT_USER_IDS);
        return recipients.isEmpty() ? payload.uuidSet(STUDENT_USER_IDS) : recipients;
    }

    private MarketNotificationRequest collectiveGoalRequest(final ContractEnvelope envelope,
                                                             final ContractPayload payload) {
        final String goalId = payload.text(GOAL_ID);
        final String courseId = payload.text(COURSE_ID);
        final String rawTitle = payload.text(ITEM_TITLE);

        if (blank(goalId) || blank(courseId) || blank(rawTitle)) {
            return missing(envelope, "goal_id, course_id or title");
        }

        final String targetUrl = TargetUrlNormalizer.normalize("/marketplace/course/" + courseId.strip());
        if (targetUrl == null) {
            return missing(envelope, "target_url");
        }

        final Set<UUID> recipients = resolveRecipients(payload);
        if (recipients.isEmpty()) {
            LOGGER.debug("Market event {} has no recipients", envelope.eventId());
            return new MarketNotificationRequest(List.of(), "", "", targetUrl,
                    envelope.eventType(), goalId, null, envelope.organizationId());
        }

        return new MarketNotificationRequest(
                List.copyOf(recipients),
                title(rawTitle, "Meta colectiva"),
                collectiveGoalBody(envelope.eventType(), payload),
                targetUrl,
                envelope.eventType(),
                goalId,
                null,
                envelope.organizationId()
        );
    }

    private String collectiveGoalBody(final String eventType, final ContractPayload payload) {
        final String benefitTitle = payload.text(BENEFIT_TITLE);
        final String coinsOutcome = payload.text(COINS_OUTCOME);
        final String cancelReason = payload.text(CANCEL_REASON);

        final String base;
        if (COLLECTIVE_GOAL_PUBLISHED.equals(eventType)) {
            base = blank(benefitTitle)
                    ? "Nueva meta colectiva disponible en el curso."
                    : "Nueva meta colectiva disponible. Beneficio: " + benefitTitle + ".";
        } else if (COLLECTIVE_GOAL_CLOSING_SOON.equals(eventType)) {
            base = "La meta colectiva cierra en menos de 24 horas.";
        } else if (COLLECTIVE_GOAL_FUNDED.equals(eventType)) {
            base = blank(benefitTitle)
                    ? "¡La meta fue alcanzada! Se cobraron tus aportes."
                    : "¡La meta fue alcanzada! Beneficio: " + benefitTitle + ".";
        } else if (COLLECTIVE_GOAL_FAILED.equals(eventType)) {
            base = "REFUNDED".equalsIgnoreCase(coinsOutcome)
                    ? "La meta no llegó al objetivo. Tus aportes fueron reintegrados."
                    : "La meta no llegó al objetivo.";
        } else {
            // CANCELLED always arrives with coins_outcome=REFUNDED per Market's AsyncAPI
            base = "COURSE_ARCHIVED".equalsIgnoreCase(cancelReason)
                    ? "La meta fue cancelada porque el curso fue archivado. Tus aportes fueron reintegrados."
                    : "La meta colectiva fue cancelada. Tus aportes fueron reintegrados.";
        }
        return TextLimiter.truncate(base, UserNotification.BODY_LENGTH);
    }

    private boolean isCollectiveGoalEvent(final String eventType) {
        return COLLECTIVE_GOAL_PUBLISHED.equals(eventType)
                || COLLECTIVE_GOAL_CLOSING_SOON.equals(eventType)
                || COLLECTIVE_GOAL_FUNDED.equals(eventType)
                || COLLECTIVE_GOAL_FAILED.equals(eventType)
                || COLLECTIVE_GOAL_CANCELLED.equals(eventType);
    }

    private MarketNotificationRequest catalogOfferRequest(final ContractEnvelope envelope,
                                                           final ContractPayload payload) {
        final String offerId = payload.text(OFFER_ID);
        final String courseId = payload.text(COURSE_ID);
        final String offerName = payload.text(OFFER_NAME);

        if (blank(offerId) || blank(courseId) || blank(offerName)) {
            return missing(envelope, "offer_id, course_id or offer_name");
        }

        final String targetUrl = TargetUrlNormalizer.normalize("/marketplace/course/" + courseId.strip());
        if (targetUrl == null) {
            return missing(envelope, "target_url");
        }

        // DEC-018: catalog offers are addressed to the course; Mercado never sends recipient_user_ids
        final UUID courseUuid = payload.uuid(COURSE_ID);
        if (courseUuid == null) {
            return missing(envelope, "course_id (not a valid UUID)");
        }
        final Set<UUID> recipients = rosterProjector.activeSnapshot(courseUuid).studentIds();

        if (recipients.isEmpty()) {
            LOGGER.debug("Market event {} has no active students in course {}", envelope.eventId(), courseId);
            return new MarketNotificationRequest(List.of(), "", "", targetUrl,
                    NEW_TRADE_AVAILABLE, offerId, null, envelope.organizationId());
        }

        final String priceText = payload.text(OFFER_PRICE);
        final String body = blank(priceText)
                ? TextLimiter.truncate("Nueva oferta en la tienda del curso.", UserNotification.BODY_LENGTH)
                : TextLimiter.truncate("Nueva oferta en la tienda del curso. Precio: " + priceText.strip() + " monedas.",
                        UserNotification.BODY_LENGTH);

        return new MarketNotificationRequest(
                List.copyOf(recipients),
                title(offerName, "Nueva oferta"),
                body,
                targetUrl,
                NEW_TRADE_AVAILABLE,
                offerId,
                null,
                envelope.organizationId()
        );
    }

    private boolean isCatalogOfferEvent(final String eventType) {
        return CATALOG_OFFER_PUBLISHED.equals(eventType) || CATALOG_OFFER_REACTIVATED.equals(eventType);
    }

    private boolean isAuctionArchiveEvent(final String eventType) {
        return AUCTION_CLOSED.equals(eventType) || AUCTION_CANCELLED.equals(eventType);
    }

    private MarketNotificationRequest missing(final ContractEnvelope envelope, final String field) {
        LOGGER.warn("Invalid market event {}. Missing or invalid {}. Skipping.", envelope.eventId(), field);
        return null;
    }

    private boolean blank(final String value) {
        return value == null || value.isBlank();
    }

    private record MarketNotificationRequest(
            List<UUID> recipients,
            String title,
            String body,
            String targetUrl,
            String notificationType,
            String tradeItemId,
            Instant auctionEndsAt,
            UUID organizationId
    ) { }
}
