package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.AuctionNoticeEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.AuctionNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionNoticeEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionClosedOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidExclusionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionNoticeRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Implementation of {@link AuctionNoticePublisher} (US-8395 / Task-11471).
 * Each notice inserts its {@code auction_notices} row and, when its
 * recipients are local, its outbox row in the caller's transaction; an
 * opening stays {@code PENDING} for the notice dispatcher.
 */
@Service
@RequiredArgsConstructor
public class AuctionNoticePublisherImpl implements AuctionNoticePublisher {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionNoticePublisherImpl.class);

    /** Namespace of the deterministic event identifiers. */
    private static final String EVENT_ID_NAMESPACE = "tpi-market:auction-notice:";

    /** Separator of the parts of a business fact key. */
    private static final String KEY_SEPARATOR = ":";

    /** Message of the null auction assertions. */
    private static final String AUCTION_NOT_NULL = "auction must not be null";

    /**
     * Bids whose students take part in the result or the cancellation: every
     * bid except the ones Accounting rejected, which never held coins.
     */
    private static final Set<AuctionBidStatus> PARTICIPANT_STATES =
            EnumSet.complementOf(EnumSet.of(AuctionBidStatus.REJECTED));

    /** Notice rows. */
    private final AuctionNoticeRepository notices;
    /** Outbox port of the notices. */
    private final AuctionNoticeEventPublisher eventPublisher;
    /** Bids, to find the participants. */
    private final AuctionBidRepository bids;
    /** Students excluded from the auction, who are no longer addressed. */
    private final AuctionBidExclusionRepository exclusions;
    /** Settlement steps, so a pending one blocks the closing notice. */
    private final AuctionSettlementStepRepository steps;
    /** Winner resolutions, to name the winner of a sale. */
    private final AuctionWinnerResolutionRepository resolutions;
    /** Producer name and destination topic. */
    private final MessagingProperties messagingProperties;
    /** Application time source. */
    private final Clock clock;

    /**
     * Derives the stable {@code event_id} of a business fact: the same fact
     * always yields the same identifier, on any instance and after a restart.
     *
     * @param dedupeKey business fact key
     * @return name-based UUID of the fact
     */
    public static UUID eventIdOf(String dedupeKey) {
        return UUID.nameUUIDFromBytes((EVENT_ID_NAMESPACE + dedupeKey).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Builds the key of a business fact.
     *
     * @param type      notice type
     * @param auctionId auction the fact is about
     * @param suffix    discriminator inside the auction, {@code null} when the
     *                  fact happens once per auction
     * @return the unique key
     */
    public static String dedupeKeyOf(AuctionNoticeType type, UUID auctionId, Object suffix) {
        String key = type.name() + KEY_SEPARATOR + auctionId;
        return suffix == null ? key : key + KEY_SEPARATOR + suffix;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void opened(AuctionEntity auction) {
        requireActiveTransaction();
        Objects.requireNonNull(auction, AUCTION_NOT_NULL);
        if (auction.getStatus() != AuctionStatus.OPEN) {
            LOGGER.warn("Skipping AUCTION_OPENED of an auction that is not open: auctionId={}, status={}",
                    auction.getId(), auction.getStatus());
            return;
        }
        record(auction, AuctionNoticeType.AUCTION_OPENED, null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void outbid(AuctionEntity auction, List<AuctionBidEntity> displaced, Long revisionId) {
        requireActiveTransaction();
        Objects.requireNonNull(auction, AUCTION_NOT_NULL);
        Objects.requireNonNull(revisionId, "revisionId must not be null");
        List<String> recipients = displaced == null ? List.of() : displaced.stream()
                .filter(bid -> bid.getStatus() == AuctionBidStatus.OUTBID)
                .map(AuctionBidEntity::getStudentId)
                .filter(Objects::nonNull).distinct().sorted().toList();
        if (recipients.isEmpty()) {
            return;
        }
        AuctionNoticeEntity notice = record(auction, AuctionNoticeType.AUCTION_OUTBID, revisionId);
        if (notice != null) {
            publish(notice, AuctionNoticePayloadDto.builder().auctionId(auction.getId()).courseId(auction.getCourseId())
                    .itemName(itemName(auction)).endsAt(utc(auction.getEndsAt())).recipientUserIds(recipients).build());
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void closed(AuctionEntity auction) {
        requireActiveTransaction();
        Objects.requireNonNull(auction, AUCTION_NOT_NULL);
        AuctionClosedOutcome outcome;
        if (auction.getStatus() == AuctionStatus.MARKED_DESERTED) {
            outcome = AuctionClosedOutcome.DESERTED;
        } else if (auction.getStatus() == AuctionStatus.CLOSED
                && !steps.existsUnsettled(auction.getOrganizationId(), auction.getId(),
                        EnumSet.allOf(AuctionSettlementStepType.class), AuctionSettlementStepStatus.CONFIRMED)) {
            outcome = AuctionClosedOutcome.SOLD;
        } else {
            LOGGER.warn("Skipping AUCTION_CLOSED while the result is not final: auctionId={}, status={}",
                    auction.getId(), auction.getStatus());
            return;
        }
        AuctionNoticeEntity notice = record(auction, AuctionNoticeType.AUCTION_CLOSED, null);
        if (notice != null) {
            String winner = outcome == AuctionClosedOutcome.SOLD ? winnerOf(auction) : null;
            publish(notice, AuctionNoticePayloadDto.builder().auctionId(auction.getId()).courseId(auction.getCourseId())
                    .itemName(itemName(auction)).outcome(outcome).winnerUserId(winner)
                    .recipientUserIds(participants(auction)).build());
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void cancelled(AuctionEntity auction, AuctionCancelCause cause) {
        requireActiveTransaction();
        Objects.requireNonNull(auction, AUCTION_NOT_NULL);
        Objects.requireNonNull(cause, "cause must not be null");
        if (auction.getStatus() != AuctionStatus.CANCELLED || auction.getStartsAt() == null) {
            LOGGER.debug("Skipping AUCTION_CANCELLED of an auction that never opened: auctionId={}, status={}",
                    auction.getId(), auction.getStatus());
            return;
        }
        AuctionNoticeEntity notice = record(auction, AuctionNoticeType.AUCTION_CANCELLED, null);
        if (notice != null) {
            publish(notice, AuctionNoticePayloadDto.builder().auctionId(auction.getId()).courseId(auction.getCourseId())
                    .itemName(itemName(auction)).cancelCause(cause).recipientUserIds(participants(auction)).build());
        }
    }

    /**
     * Writes the outbox row of a notice whose recipients are resolved, with
     * its stable {@code event_id} and the course as Kafka key, and marks the
     * notice {@code DISPATCHED}. Used here and by the notice dispatcher, always
     * inside the caller's transaction.
     *
     * @param notice  persisted notice row
     * @param payload payload to publish
     */
    public void publish(AuctionNoticeEntity notice, AuctionNoticePayloadDto payload) {
        Instant now = Instant.now(clock);
        EventEnvelope<AuctionNoticePayloadDto> envelope = new EventEnvelope<>(notice.getEventId(),
                notice.getEventType().name(), 1, now, messagingProperties.getProducer(), payload);
        eventPublisher.publish(messagingProperties.getTopics().getMarketEvents(), notice.getOrganizationId(),
                notice.getId(), notice.getCourseId(), envelope);
        notice.setDispatchedAt(now);
        notice.setStatus(AuctionNoticeStatus.DISPATCHED);
    }

    /**
     * Reads the name of the auctioned item, carried by every notice.
     *
     * @param auction auction of the notice
     * @return the item name, or {@code null} without a snapshot
     */
    public static String itemName(AuctionEntity auction) {
        return auction.getItemSnapshot() == null ? null : auction.getItemSnapshot().getItemName();
    }

    /**
     * Converts a stored UTC wall time to an instant.
     *
     * @param value stored value, may be {@code null}
     * @return the instant, or {@code null}
     */
    public static Instant utc(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    /**
     * Inserts the {@code PENDING} notice row unless its business fact was
     * already announced.
     *
     * @param auction auction of the notice
     * @param type    notice type
     * @param suffix  discriminator inside the auction, or {@code null}
     * @return the persisted row, or {@code null} when the fact was announced
     */
    private AuctionNoticeEntity record(AuctionEntity auction, AuctionNoticeType type, Object suffix) {
        String dedupeKey = dedupeKeyOf(type, auction.getId(), suffix);
        if (notices.existsByDedupeKey(dedupeKey)) {
            LOGGER.info("Auction notice already recorded, skipping duplicate: dedupeKey={}", dedupeKey);
            return null;
        }
        return notices.saveAndFlush(AuctionNoticeEntity.builder()
                .eventId(eventIdOf(dedupeKey))
                .dedupeKey(dedupeKey)
                .organizationId(auction.getOrganizationId())
                .auctionId(auction.getId())
                .courseId(auction.getCourseId())
                .eventType(type)
                .status(AuctionNoticeStatus.PENDING)
                .attempts(0)
                .createdAt(Instant.now(clock))
                .build());
    }

    /**
     * Lists the students who took part in the auction and were not excluded.
     * A withdrawn entry does not count, so a student who withdrew and did not
     * bid again gets no notice, with or without a re-bid, and one who entered
     * again is counted through the live entry only.
     *
     * @param auction auction of the notice
     * @return distinct, sorted student identifiers
     */
    private List<String> participants(AuctionEntity auction) {
        return bids.findByOrganizationIdAndAuctionIdAndStatusInOrderByIdAsc(auction.getOrganizationId(),
                auction.getId(), PARTICIPANT_STATES).stream()
                .filter(bid -> bid.getWithdrawnAt() == null)
                .map(AuctionBidEntity::getStudentId).filter(Objects::nonNull).distinct()
                .filter(student -> exclusions.findByOrganizationIdAndAuctionIdAndStudentId(
                        auction.getOrganizationId(), auction.getId(), student).isEmpty())
                .sorted().toList();
    }

    /**
     * Finds the winner of a sold auction.
     *
     * @param auction sold auction
     * @return the winner's student identifier, or {@code null} when unknown
     */
    private String winnerOf(AuctionEntity auction) {
        return resolutions.findByOrganizationIdAndAuctionId(auction.getOrganizationId(), auction.getId())
                .flatMap(resolution -> bids.findById(resolution.getWinningBidId()))
                .map(AuctionBidEntity::getStudentId).orElse(null);
    }

    /**
     * Validates that an active database transaction is present.
     */
    private static void requireActiveTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("AuctionNoticePublisher requires an active transaction");
        }
    }
}
