package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

/**
 * Draft creation and edition (US-8394 T02, Task-8409). The launch write gate
 * runs first, so nothing about the body or the auction leaks to a caller
 * without write access.
 */
@Service
@RequiredArgsConstructor
public class AuctionDraftService {

    /** Shared launch gate and parser. */
    private final AuctionLaunchService launchRules;
    /** Database transaction collaborator. */
    private final AuctionDraftWriter writer;
    /** Cohort cutoff of scheduled auctions, resolved outside any transaction. */
    private final AuctionScheduleValidator scheduleRules;

    /**
     * Authorizes, validates and persists a possibly incomplete draft.
     * @param organizationId organization of the caller; the draft belongs to it
     * @param courseId target cohort
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param body launch-shaped JSON with at least mode and lot
     * @return persisted draft
     */
    public AuctionResponseDto create(UUID organizationId, String courseId, String userId, Set<UserRole> roles,
                                     JsonNode body) {
        launchRules.authorizeWrite(courseId, userId, roles);
        return writer.create(organizationId, courseId, userId, launchRules.parsePartial(body));
    }

    /**
     * Authorizes and applies a JSON Merge Patch to a draft or scheduled auction.
     * A scheduled auction needs the cohort cutoff from Cursos: it is resolved
     * after the read-only checks and before the write transaction opens.
     * @param organizationId organization of the caller; the auction must belong to it
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param roles authenticated roles
     * @param patch merge patch with the mandatory version
     * @return updated auction
     */
    public AuctionResponseDto update(UUID organizationId, String courseId, UUID auctionId, String userId,
                                     Set<UserRole> roles, JsonNode patch) {
        launchRules.authorizeWrite(courseId, userId, roles);
        LocalDateTime cohortCutoff = writer.requiresCohortCutoff(organizationId, courseId, auctionId, patch)
                ? scheduleRules.resolveCutoff(courseId) : null;
        return writer.update(organizationId, courseId, auctionId, patch, cohortCutoff);
    }
}
