package com.utn.socialnotifications.chat.moderation.history.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.moderation.history.ModerationHistoryAuditor;
import com.utn.socialnotifications.chat.moderation.history.ModerationHistoryFilter;
import com.utn.socialnotifications.chat.moderation.history.ModerationHistoryService;
import com.utn.socialnotifications.chat.moderation.history.dto.ModerationHistoryResponse;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only moderation history for the backoffice (HU 3/20 - T02, T03).
 *
 * <p>The multi-word query parameter travels {@code course_id}, the spelling the sibling
 * retention-decisions endpoint already uses and the one the front was corrected to send. The body
 * travels snake_case like every other chat body.</p>
 *
 * <p>The permission gate refuses callers before the query runs, so a caller who is not allowed never
 * reaches a row.</p>
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/admin/moderation")
@Tag(name = "Chat Moderation History", description = "Read-only moderation history for backoffice")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class ModerationHistoryController {

    /** Page size served when the caller asks for none. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** The history read. */
    private final ModerationHistoryService historyService;

    /** The trace every read leaves. */
    private final ModerationHistoryAuditor auditor;

    /** Hides a requested course from another organization. */
    private final OrganizationResourceGuard organizationGuard;

    /**
     * Creates the controller.
     *
     * @param service the history read.
     * @param historyAuditor the trace every read leaves.
     * @param resourceGuard organization-aware course guard.
     */
    @Autowired
    public ModerationHistoryController(final ModerationHistoryService service,
                                       final ModerationHistoryAuditor historyAuditor,
                                       final OrganizationResourceGuard resourceGuard) {
        this.historyService = Objects.requireNonNull(service);
        this.auditor = Objects.requireNonNull(historyAuditor);
        this.organizationGuard = Objects.requireNonNull(resourceGuard);
    }

    /**
     * Reads a page of moderation history, newest first.
     *
     * <p>Every filter is optional and they combine. The range is half-open, {@code [from, to)}. The
     * order is fixed by the incident timestamp and is not configurable: a sort the caller sends is
     * ignored. The page is capped at {@value ModerationHistoryService#MAX_PAGE_SIZE} records.</p>
     *
     * @param courseId optional course filter.
     * @param userId optional filter by the author of the moderated message.
     * @param from optional inclusive lower bound of the range (ISO-8601).
     * @param to optional exclusive upper bound of the range (ISO-8601).
     * @param pageable page to read and its size.
     * @param readerIdHeader gateway identity of the caller.
     * @param userRolesHeader gateway roles of the caller.
     * @return the page of history records.
     */
    @GetMapping("/history")
    @RequirePermission(value = "notifications.moderation-history.read", legacyRoles = {"ADMIN", "GESTOR"})
    @Operation(summary = "Read the moderation history",
            description = "Returns moderation incidents, blocked messages and appeals, newest first. "
                    + "Filters by course, by the author of the message and by a half-open date range. "
                    + "Restricted to the backoffice roles; every read is traced.")
    @ApiResponse(responseCode = "200", description = "History page returned")
    @ApiResponse(responseCode = "400", description = "Invalid date range or malformed filter")
    @ApiResponse(responseCode = "403", description = "Caller does not hold a backoffice role")
    public ResponseEntity<Page<ModerationHistoryResponse>> getHistory(
            @Parameter(description = "Optional course filter")
            @RequestParam(name = "course_id", required = false) final UUID courseId,
            @Parameter(description = "Optional filter by the author of the moderated message")
            @RequestParam(name = "user_id", required = false) final UUID userId,
            @Parameter(description = "Optional inclusive start of the range (ISO-8601)")
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) final Instant from,
            @Parameter(description = "Optional exclusive end of the range (ISO-8601)")
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) final Instant to,
            @PageableDefault(size = DEFAULT_PAGE_SIZE) final Pageable pageable,
            @RequestHeader(value = IdentityHeaders.USER_ID, required = false) final String readerIdHeader,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) final String userRolesHeader) {

        if (courseId != null) {
            organizationGuard.requireCourse(courseId);
        }
        final ModerationHistoryFilter filter = new ModerationHistoryFilter(
                organizationGuard.currentOrganizationId(), courseId, userId, from, to);
        final Page<ModerationHistoryResponse> page = historyService.search(filter, pageable)
                .map(ModerationHistoryResponse::fromEntry);

        auditor.recordQuery(readerId(readerIdHeader), userRolesHeader, filter, page.getNumberOfElements());

        return ResponseEntity.ok(page);
    }

    /**
     * Reads the caller identity the gateway sent, for the trace alone.
     *
     * <p>An absent or unreadable value is not a refusal here: what the caller may do was already
     * decided by the role, and a trace that says the identity was missing is more useful than a
     * request rejected for a header the gateway is supposed to guarantee.</p>
     *
     * @param readerIdHeader raw {@code X-User-Id} value, may be {@code null}.
     * @return the identifier, or {@code null} when none travelled.
     */
    private UUID readerId(final String readerIdHeader) {
        if (readerIdHeader == null || readerIdHeader.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(readerIdHeader.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
