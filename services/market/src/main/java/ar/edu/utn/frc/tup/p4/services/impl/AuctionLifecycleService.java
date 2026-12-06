package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.Set;
import java.util.UUID;

/**
 * Scheduling, opening now and cancellation of auctions before they open
 * (US-8394 T02, Task-8409; audit F1-001 / F1-002), and their manual close
 * (US-8397). The launch write gate runs first, so nothing about the body or
 * the auction leaks to a caller without write access.
 */
@Service
@RequiredArgsConstructor
public class AuctionLifecycleService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionLifecycleService.class);

    /** Shared launch gate. */
    private final AuctionLaunchService launchRules;
    /** Database transaction collaborator. */
    private final AuctionLifecycleWriter writer;
    /** Shared closing transaction of the sweep and the manual close. */
    private final AuctionClosureWriter closureWriter;
    /** Cohort cutoff of scheduled auctions, resolved outside any transaction. */
    private final AuctionScheduleValidator scheduleRules;

    /**
     * Authorizes and schedules a complete draft. The cohort cutoff comes from
     * Cursos: it is resolved after the read-only checks and before the write
     * transaction opens.
     * @param organizationId organization of the caller; the auction must belong to it
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param body scheduled start and mandatory version
     * @return scheduled auction
     */
    public AuctionResponseDto schedule(UUID organizationId, String courseId, UUID auctionId, String userId,
                                       Set<UserRole> roles, JsonNode body) {
        launchRules.authorizeWrite(courseId, userId, roles);
        writer.checkSchedule(organizationId, courseId, auctionId, body);
        return writer.schedule(organizationId, courseId, auctionId, body, scheduleRules.resolveCutoff(courseId));
    }

    /**
     * Authorizes and opens a complete draft now (audit F1-001 / F1-002). The
     * cohort cutoff is resolved like in {@link #schedule}: after the read-only
     * checks and before the write transaction opens.
     * @param organizationId organization of the caller; the auction must belong to it
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param body mandatory version
     * @return opened auction
     */
    public AuctionResponseDto open(UUID organizationId, String courseId, UUID auctionId, String userId,
                                   Set<UserRole> roles, JsonNode body) {
        launchRules.authorizeWrite(courseId, userId, roles);
        writer.checkOpen(organizationId, courseId, auctionId, body);
        AuctionResponseDto opened = writer.open(organizationId, courseId, auctionId, body,
                scheduleRules.resolveCutoff(courseId));
        LOGGER.info("Auction {} opened now by staff", auctionId);
        return opened;
    }

    /**
     * Authorizes and cancels a draft, scheduled or open auction.
     * @param organizationId organization of the caller; the auction must belong to it
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param body mandatory version
     * @return cancelled auction
     */
    public AuctionResponseDto cancel(UUID organizationId, String courseId, UUID auctionId, String userId,
                                     Set<UserRole> roles, JsonNode body) {
        launchRules.authorizeWrite(courseId, userId, roles);
        return writer.cancel(organizationId, courseId, auctionId, body);
    }

    /**
     * Authorizes and closes an open auction before its scheduled end, with the
     * same settlement path as the expiry sweep (US-8397): winner evaluation
     * when a confirmed bid exists, deserted otherwise.
     * @param organizationId organization of the caller
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param body mandatory version
     * @return auction after closing
     */
    public AuctionResponseDto close(UUID organizationId, String courseId, UUID auctionId, String userId,
                                    Set<UserRole> roles, JsonNode body) {
        launchRules.authorizeWrite(courseId, userId, roles);
        long expectedVersion = AuctionVersionGuard.requireVersion(body);
        AuctionLifecycleWriter.requireOnly(body, AuctionLifecycleWriter.CLOSE_FIELDS);
        AuctionResponseDto closed = closureWriter.closeManually(organizationId, courseId, auctionId,
                expectedVersion);
        LOGGER.info("Auction {} closed manually: status={}", auctionId, closed.getStatus());
        return closed;
    }
}
