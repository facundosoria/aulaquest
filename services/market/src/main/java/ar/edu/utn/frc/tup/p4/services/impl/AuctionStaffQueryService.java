package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidHistoryItemDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionDraftQuery;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionListItemDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionManageQuery;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidHistoryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionDraftSort;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionHistorySort;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidHistoryView;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionManageSpecification;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Staff reads of pre-opening auctions (US-8394 T02). */
@Service
@RequiredArgsConstructor
public class AuctionStaffQueryService {

    /** Largest page the listing serves; a bigger request is clamped. */
    private static final int MAX_PAGE_SIZE = 100;
    /** Smallest page the listing serves. */
    private static final int MIN_PAGE_SIZE = 1;
    /** States the listing serves. */
    private static final List<AuctionStatus> LISTED = List.of(AuctionStatus.DRAFT, AuctionStatus.SCHEDULED);
    /** States the history listing serves (all post-OPEN and cancelled states). */
    private static final List<AuctionStatus> HISTORY_STATUSES = List.of(
            AuctionStatus.CANCELLED, AuctionStatus.MARKED_DESERTED,
            AuctionStatus.EVALUATING_WINNER, AuctionStatus.CONFIRMING_LEDGER,
            AuctionStatus.CREDITING_ITEM, AuctionStatus.RELEASING_LOSERS,
            AuctionStatus.CLOSED, AuctionStatus.FAILED_SETTLEMENT);
    /** Message of every rejected query parameter. */
    private static final String INVALID_QUERY = "El pedido de listado de subastas no es válido.";
    /** Group of the professor screen: every state after bidding but CANCELLED. */
    private static final String ENDED_GROUP = "ENDED";

    /** Courses assignment authorization. */
    private final CourseMembershipService memberships;
    /** Courses market availability gate. */
    private final CourseMarketAvailabilityService market;
    /** Auction persistence. */
    private final AuctionRepository auctions;
    /** Confirmed bid revisions, the bid history of an auction. */
    private final AuctionBidRevisionRepository revisions;
    /** Display names of the course roster. */
    private final CohortStudentNames studentNames;
    /** Best bid and final phase of the open auctions of a listing. */
    private final AuctionQueryService listing;

    /**
     * Lists every auction of the course, filtered, ordered and paged by the
     * database: the professor's auction section in one call.
     * @param organizationId organization of the caller; only its auctions are listed
     * @param courseId cohort to consult
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param query page, size, ordering, state group, mode and lot search
     * @return the requested page
     */
    @Transactional(readOnly = true)
    public PageResponseDto<AuctionListItemDto> listForManagement(UUID organizationId, String courseId,
            String userId, Set<UserRole> roles, AuctionManageQuery query) {
        authorize(courseId, userId, roles);
        Pageable pageable = pageable(query.page(), query.size());
        AuctionDraftSort ordering = query.sort() == null ? AuctionDraftSort.SCHEDULE
                : AuctionDraftSort.fromWire(query.sort()).orElseThrow(
                        () -> invalid("sort", MarketErrorCode.VALIDATION_INVALID_VALUE));
        AuctionMode mode = query.mode() == null ? null : Arrays.stream(AuctionMode.values())
                .filter(value -> value.name().equals(query.mode())).findFirst()
                .orElseThrow(() -> invalid("mode", MarketErrorCode.VALIDATION_INVALID_VALUE));
        Page<AuctionEntity> page = auctions.findAll(AuctionManageSpecification.matching(organizationId, courseId,
                statusesOf(query.status()), mode, query.q(), ordering), pageable);
        return PageResponseDto.from(listing.staffItems(organizationId, page));
    }

    /**
     * States of one group of the professor screen: ENDED gathers every state
     * after bidding except CANCELLED.
     * @param group wire group, or {@code null} for every state
     * @return the states to list
     */
    static List<AuctionStatus> statusesOf(String group) {
        if (group == null) {
            return List.of(AuctionStatus.values());
        }
        if (ENDED_GROUP.equals(group)) {
            return HISTORY_STATUSES.stream().filter(status -> status != AuctionStatus.CANCELLED).toList();
        }
        return Arrays.stream(AuctionStatus.values())
                .filter(status -> status.name().equals(group) && (status == AuctionStatus.OPEN
                        || status == AuctionStatus.CANCELLED || LISTED.contains(status)))
                .findFirst().map(List::of)
                .orElseThrow(() -> invalid("status", MarketErrorCode.VALIDATION_INVALID_VALUE));
    }

    /**
     * Lists every confirmed offer of an auction of the course, newest first.
     * Staff see the amounts even on blind auctions.
     * @param organizationId organization of the caller
     * @param courseId cohort the auction must belong to
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param page zero-based page index
     * @param size requested page size, clamped to the maximum
     * @return the requested page of offers
     */
    @Transactional(readOnly = true)
    public PageResponseDto<AuctionBidHistoryItemDto> bids(UUID organizationId, String courseId, UUID auctionId,
            String userId, Set<UserRole> roles, int page, int size) {
        authorize(courseId, userId, roles);
        Pageable pageable = pageable(page, size);
        if (auctions.findByOrganizationIdAndIdAndCourseId(organizationId, auctionId, courseId).isEmpty()) {
            throw new AuctionNotFoundException("La subasta no existe en el curso " + courseId);
        }
        Page<AuctionBidHistoryView> result = revisions.pageAuctionHistory(organizationId, auctionId, pageable);
        Map<String, String> names = result.isEmpty() ? Map.of() : studentNames.of(organizationId, courseId);
        return PageResponseDto.from(result.map(row -> new AuctionBidHistoryItemDto(row.getRevisionId(),
                row.getStudentId(), names.get(row.getStudentId()), row.getAmount(), row.getPlacedAt(),
                historyStatus(row))));
    }

    /**
     * Derives the state of one offer: an earlier revision of a bid was
     * replaced; the latest one carries the state of the bid.
     * @param row revision with the state of its bid
     * @return the state of the offer
     */
    private static AuctionBidHistoryStatus historyStatus(AuctionBidHistoryView row) {
        if (row.getRevisionSequence() < row.getLatestSequence()) {
            return AuctionBidHistoryStatus.REPLACED;
        }
        if (row.getWithdrawnAt() != null || row.getBidStatus() == AuctionBidStatus.WITHDRAWN) {
            return AuctionBidHistoryStatus.WITHDRAWN;
        }
        return row.getBidStatus() == AuctionBidStatus.WINNING
                ? AuctionBidHistoryStatus.WINNING : AuctionBidHistoryStatus.ACTIVE;
    }

    /**
     * Validates the page request and clamps its size.
     * @param page zero-based page index
     * @param size requested page size
     * @return the page to read
     */
    private static Pageable pageable(int page, int size) {
        if (page < 0) {
            throw invalid("page", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        if (size < MIN_PAGE_SIZE) {
            throw invalid("size", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        return PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE));
    }

    /**
     * Reads one auction of the course in any state.
     * @param organizationId organization of the caller
     * @param courseId cohort the auction must belong to
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @return the auction with its version
     */
    @Transactional(readOnly = true)
    public AuctionResponseDto detail(UUID organizationId, String courseId, UUID auctionId, String userId,
                                     Set<UserRole> roles) {
        authorize(courseId, userId, roles);
        return auctions.findByOrganizationIdAndIdAndCourseId(organizationId, auctionId, courseId)
                .map(AuctionResponseDto::from)
                .orElseThrow(() -> new AuctionNotFoundException("La subasta no existe en el curso " + courseId));
    }

    /**
     * Lists the draft and scheduled auctions of the course, one page at a time.
     * @param organizationId organization of the caller; only its auctions are listed
     * @param courseId cohort to consult
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param query page, size, ordering and state filter as the client sent them
     * @return the requested page
     */
    @Transactional(readOnly = true)
    public PageResponseDto<AuctionResponseDto> listDrafts(UUID organizationId, String courseId, String userId,
            Set<UserRole> roles, AuctionDraftQuery query) {
        authorize(courseId, userId, roles);
        if (query.page() < 0) {
            throw invalid("page", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        if (query.size() < MIN_PAGE_SIZE) {
            throw invalid("size", MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        }
        AuctionDraftSort ordering = query.sort() == null ? AuctionDraftSort.SCHEDULE
                : AuctionDraftSort.fromWire(query.sort()).orElseThrow(
                        () -> invalid("sort", MarketErrorCode.VALIDATION_INVALID_VALUE));
        List<AuctionStatus> statuses = query.status() == null ? LISTED : List.of(listedStatus(query.status()));
        Pageable pageable = PageRequest.of(query.page(), Math.min(query.size(), MAX_PAGE_SIZE));
        Page<AuctionResponseDto> result = pageOf(organizationId, courseId, statuses, ordering, pageable)
                .map(AuctionResponseDto::from);
        return PageResponseDto.from(result);
    }

    private Page<AuctionEntity> pageOf(UUID organizationId, String courseId,
            List<AuctionStatus> statuses, AuctionDraftSort ordering, Pageable pageable) {
        return switch (ordering) {
            case SCHEDULE -> auctions.pageBeforeOpeningBySchedule(organizationId, courseId, statuses, pageable);
            case UPDATED_DESC -> auctions.pageBeforeOpeningByUpdate(organizationId, courseId, statuses, pageable);
            case CREATED_DESC -> auctions.pageBeforeOpeningByCreation(organizationId, courseId, statuses, pageable);
        };
    }

    private static AuctionStatus listedStatus(String status) {
        return LISTED.stream().filter(listed -> listed.name().equals(status)).findFirst()
                .orElseThrow(() -> invalid("status", MarketErrorCode.VALIDATION_INVALID_VALUE));
    }

    /**
     * Lists the history (ended, closed and cancelled) auctions of the
     * course, one page at a time.
     * @param organizationId organization of the caller
     * @param courseId cohort to consult
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param page zero-based page index
     * @param size requested page size, clamped to the maximum
     * @param sort wire name of the ordering, or {@code null} for default
     * @param status optional status filter, or {@code null} for all
     * @return the requested page
     */
    @Transactional(readOnly = true)
    public PageResponseDto<AuctionResponseDto> listHistory(UUID organizationId, String courseId, String userId,
            Set<UserRole> roles, int page, int size, String sort, String status) {
        authorize(courseId, userId, roles);
        Pageable pageable = pageable(page, size);
        AuctionHistorySort ordering = sort == null ? AuctionHistorySort.FINISHED_DESC
                : AuctionHistorySort.fromWire(sort).orElseThrow(
                        () -> invalid("sort", MarketErrorCode.VALIDATION_INVALID_VALUE));
        List<AuctionStatus> statuses = status == null ? HISTORY_STATUSES : List.of(historyStatus(status));
        Page<AuctionResponseDto> result = pageOfHistory(organizationId, courseId, statuses, ordering, pageable)
                .map(AuctionResponseDto::from);
        return PageResponseDto.from(result);
    }

    private Page<AuctionEntity> pageOfHistory(UUID organizationId, String courseId,
            List<AuctionStatus> statuses, AuctionHistorySort ordering, Pageable pageable) {
        return switch (ordering) {
            case FINISHED_DESC -> auctions.pageHistoryByFinished(organizationId, courseId, statuses, pageable);
            case UPDATED_DESC -> auctions.pageHistoryByUpdate(organizationId, courseId, statuses, pageable);
            case CREATED_DESC -> auctions.pageHistoryByCreation(organizationId, courseId, statuses, pageable);
        };
    }

    private static AuctionStatus historyStatus(String status) {
        return HISTORY_STATUSES.stream().filter(history -> history.name().equals(status)).findFirst()
                .orElseThrow(() -> invalid("status", MarketErrorCode.VALIDATION_INVALID_VALUE));
    }

    /**
     * Applies the staff read gate: ADMIN bypasses the assignment, a professor
     * or GESTOR needs read access to the course (read-only ones included),
     * and the market must be enabled.
     * @param courseId cohort to consult
     * @param userId gateway identity of the caller
     * @param roles authenticated roles of the caller
     */
    private void authorize(String courseId, String userId, Set<UserRole> roles) {
        AuctionStaffGate.require(memberships, courseId, userId, roles, CourseAccessLevel.READ,
                "Consultar subastas en preparación requiere el staff del curso.");
        market.requireEnabled(courseId, userId);
    }

    private static InvalidRequestException invalid(String field, MarketErrorCode code) {
        return new InvalidRequestException(field, INVALID_QUERY, code, Map.of());
    }
}
