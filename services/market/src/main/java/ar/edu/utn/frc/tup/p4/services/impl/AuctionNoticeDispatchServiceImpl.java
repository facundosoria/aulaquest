package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.AuctionNoticeProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.AuctionNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionNoticeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionNoticeRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticeDispatchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Implementation of {@link AuctionNoticeDispatchService} (US-8395 /
 * Task-11471), following {@code GoalNotificationDispatchServiceImpl}: each
 * notice or auction is handled in its own transaction, and a failure is
 * recorded in a separate one so it never blocks the batch.
 */
@Service
public class AuctionNoticeDispatchServiceImpl implements AuctionNoticeDispatchService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionNoticeDispatchServiceImpl.class);

    /** Terminal states the sweep announces. */
    private static final Set<AuctionStatus> TERMINAL_STATES =
            EnumSet.of(AuctionStatus.CLOSED, AuctionStatus.MARKED_DESERTED, AuctionStatus.CANCELLED);

    /** Notice types that announce a terminal state. */
    private static final Set<AuctionNoticeType> FINAL_NOTICES =
            EnumSet.of(AuctionNoticeType.AUCTION_CLOSED, AuctionNoticeType.AUCTION_CANCELLED);

    /** Notice rows. */
    private final AuctionNoticeRepository notices;
    /** Auctions. */
    private final AuctionRepository auctions;
    /** Course roster of an opening. */
    private final CourseCohortClient courseCohortClient;
    /** Domain publisher writing the outbox rows. */
    private final AuctionNoticePublisherImpl publisher;
    /** Transaction boundary of each notice. */
    private final TransactionTemplate transactionTemplate;
    /** Batch size, attempts and look-back of the sweeps. */
    private final AuctionNoticeProperties properties;

    /**
     * Builds the service.
     *
     * @param noticeRepository  notice rows
     * @param auctionRepository auctions
     * @param cohortClient      course roster client
     * @param noticePublisher   domain publisher
     * @param txTemplate        transaction template
     * @param settings          {@code market.auctions.notices.*}
     */
    public AuctionNoticeDispatchServiceImpl(AuctionNoticeRepository noticeRepository,
            AuctionRepository auctionRepository, CourseCohortClient cohortClient,
            AuctionNoticePublisherImpl noticePublisher, TransactionTemplate txTemplate,
            AuctionNoticeProperties settings) {
        this.notices = noticeRepository;
        this.auctions = auctionRepository;
        this.courseCohortClient = cohortClient;
        this.publisher = noticePublisher;
        this.transactionTemplate = txTemplate;
        this.properties = settings;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void dispatchPendingNotices() {
        for (AuctionNoticeEntity pending : notices.findByStatusOrderByIdAsc(AuctionNoticeStatus.PENDING,
                Limit.of(properties.getBatchSize()))) {
            dispatch(pending.getId());
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void announceTerminalAuctions() {
        LocalDateTime since = LocalDateTime.now().minus(properties.getTerminalLookback());
        List<UUID> ids = notices.findTerminalWithoutFinalNotice(TERMINAL_STATES, FINAL_NOTICES, since,
                Limit.of(properties.getBatchSize()));
        for (UUID auctionId : ids) {
            try {
                transactionTemplate.executeWithoutResult(status -> auctions.findByIdForUpdate(auctionId)
                        .ifPresent(this::announceTerminal));
            } catch (RuntimeException ex) {
                LOGGER.warn("Failed to announce terminal auction auctionId={}: {}", auctionId, ex.getMessage(), ex);
            }
        }
    }

    /**
     * Announces one locked terminal auction.
     *
     * @param auction auction re-read under its row lock
     */
    private void announceTerminal(AuctionEntity auction) {
        if (auction.getStatus() == AuctionStatus.CANCELLED) {
            publisher.cancelled(auction, AuctionCancelCause.ADMINISTRATIVE);
        } else {
            publisher.closed(auction);
        }
    }

    /**
     * Dispatches one pending notice in its own transaction.
     *
     * @param noticeId notice identifier
     */
    private void dispatch(Long noticeId) {
        try {
            transactionTemplate.executeWithoutResult(status -> notices.findById(noticeId)
                    .filter(notice -> notice.getStatus() == AuctionNoticeStatus.PENDING)
                    .ifPresent(this::dispatchOpening));
        } catch (RuntimeException ex) {
            LOGGER.warn("Failed to dispatch auction notice id={}: {}", noticeId, ex.getMessage(), ex);
            recordFailure(noticeId, String.valueOf(ex.getMessage()));
        }
    }

    /**
     * Resolves the students of the course and publishes the opening. A
     * notice of any other type is never pending: it is published with its
     * change, so it is marked failed instead of guessed.
     *
     * @param notice pending notice
     */
    private void dispatchOpening(AuctionNoticeEntity notice) {
        AuctionEntity auction = auctions.findByOrganizationIdAndId(notice.getOrganizationId(), notice.getAuctionId())
                .orElse(null);
        if (notice.getEventType() != AuctionNoticeType.AUCTION_OPENED || auction == null) {
            fail(notice, "Pending auction notice cannot be resolved: type=" + notice.getEventType());
            return;
        }
        if (auction.getStatus() != AuctionStatus.OPEN) {
            fail(notice, "Superseded: the auction is " + auction.getStatus() + " before its opening was announced");
            return;
        }
        publisher.publish(notice, AuctionNoticePayloadDto.builder().auctionId(auction.getId())
                .courseId(auction.getCourseId()).itemName(AuctionNoticePublisherImpl.itemName(auction))
                .mode(auction.getMode())
                .startsAt(AuctionNoticePublisherImpl.utc(auction.getStartsAt()))
                .endsAt(AuctionNoticePublisherImpl.utc(auction.getEndsAt()))
                .recipientUserIds(students(auction)).build());
    }

    /**
     * Lists the students of the course, without the staff member who created
     * the auction.
     *
     * @param auction opened auction
     * @return distinct, sorted student identifiers
     * @throws CourseServiceUnavailableException when Cursos does not answer
     */
    private List<String> students(AuctionEntity auction) {
        CohortStudentRoster roster = courseCohortClient.listCohortStudents(auction.getOrganizationId(), auction.getCourseId());
        if (roster == null || !roster.available()) {
            throw new CourseServiceUnavailableException(
                    "Cursos no entregó la lista de alumnos del curso " + auction.getCourseId());
        }
        if (roster.students() == null) {
            return List.of();
        }
        return roster.students().stream().map(CohortStudent::studentId)
                .filter(id -> id != null && !id.isBlank() && !id.equals(auction.getCreatedBy()))
                .distinct().sorted().toList();
    }

    /**
     * Marks a notice permanently failed inside the current transaction.
     *
     * @param notice notice that cannot be published
     * @param reason why
     */
    private static void fail(AuctionNoticeEntity notice, String reason) {
        LOGGER.error("Auction notice id={} failed permanently: {}", notice.getId(), reason);
        notice.setStatus(AuctionNoticeStatus.FAILED);
        notice.setLastError(reason);
    }

    /**
     * Records a failed attempt in a new transaction, failing the notice once
     * the maximum attempts are reached.
     *
     * @param noticeId     notice identifier
     * @param errorMessage message of the failure
     */
    private void recordFailure(Long noticeId, String errorMessage) {
        try {
            TransactionTemplate requiresNew = new TransactionTemplate(
                    Objects.requireNonNull(transactionTemplate.getTransactionManager()));
            requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            requiresNew.executeWithoutResult(status -> notices.findById(noticeId)
                    .filter(notice -> notice.getStatus() == AuctionNoticeStatus.PENDING)
                    .ifPresent(notice -> {
                        int attempts = notice.getAttempts() + 1;
                        notice.setAttempts(attempts);
                        notice.setLastError(errorMessage);
                        if (attempts >= properties.getMaxAttempts()) {
                            LOGGER.error("Auction notice id={} failed after {} attempts", noticeId, attempts);
                            notice.setStatus(AuctionNoticeStatus.FAILED);
                        }
                    }));
        } catch (RuntimeException ex) {
            LOGGER.warn("Failed to record the failure of auction notice id={}: {}", noticeId, ex.getMessage(), ex);
        }
    }
}
