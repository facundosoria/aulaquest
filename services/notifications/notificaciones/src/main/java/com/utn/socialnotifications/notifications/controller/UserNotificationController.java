package com.utn.socialnotifications.notifications.controller;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.digest.NotificationDigestResponse;
import com.utn.socialnotifications.notifications.digest.NotificationDigestService;
import com.utn.socialnotifications.notifications.dto.UnreadCountResponse;
import com.utn.socialnotifications.notifications.dto.UserNotificationsResponse;
import com.utn.socialnotifications.notifications.filter.CategorySummaryResponse;
import com.utn.socialnotifications.notifications.filter.NotificationCategorySummaryService;
import com.utn.socialnotifications.notifications.filter.NotificationFilter;
import com.utn.socialnotifications.notifications.filter.NotificationFilterParser;
import com.utn.socialnotifications.notifications.filter.NotificationFilterQuery;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.notifications.stream.NotificationStreamRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * REST API for the notification bell: unread count, history and read tracking.
 *
 * <p>Every endpoint requires a user identity validated by the gateway: {@code @PreAuthorize} at
 * the class level rejects an anonymous caller with 401 and a non-{@code user} principal (for
 * example a service-to-service call) with 403, mirroring {@link NotificationController}. The
 * caller identifier always comes from the {@link GatewayPrincipal} the security filter chain
 * attaches to the request; there is no header fallback, so a request cannot claim an identity the
 * gateway did not vouch for.
 */
@RestController
@RequestMapping({"${app.api.private-path}", "${app.api.private-path}/user"})
@Tag(name = "User Notifications", description = "Centro de notificaciones del usuario (Campana, Historial, Badge y SSE)")
@PreAuthorize("isAuthenticated() and principal.isUser()")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class UserNotificationController {

    /** HTTP status code documented on every endpoint for a caller with no valid identity. */
    private static final String NOT_AUTHENTICATED_CODE = "401";

    /** Swagger description shared by every {@value #NOT_AUTHENTICATED_CODE} response. */
    private static final String NOT_AUTHENTICATED_DESCRIPTION = "The request carries no valid identity.";

    /** HTTP status code documented on every endpoint for a non-user (for example service) principal. */
    private static final String FORBIDDEN_CODE = "403";

    /** Swagger description shared by every {@value #FORBIDDEN_CODE} response. */
    private static final String FORBIDDEN_DESCRIPTION = "The caller is not a user principal.";

    /** Per-user notification use cases. */
    private final UserNotificationService userNotificationService;

    /** Open server-sent connections for the bell. */
    private final NotificationStreamRegistry notificationStreamRegistry;

    /** Validates the bell filter parameters. */
    private final NotificationFilterParser filterParser;

    /** Builds the category list of the bell filter. */
    private final NotificationCategorySummaryService categorySummaryService;

    /** Consolidates notifications into smart digest groups. */
    private final NotificationDigestService notificationDigestService;

    /**
     * Creates the controller.
     *
     * @param service per-user notification use cases.
     * @param streamRegistry open server-sent connections for the bell.
     * @param parser bell filter parser.
     * @param summaries category list builder.
     * @param digestService optional digest service.
     */
    @Autowired
    public UserNotificationController(final UserNotificationService service,
                                      final NotificationStreamRegistry streamRegistry,
                                      final NotificationFilterParser parser,
                                      final NotificationCategorySummaryService summaries,
                                      @Autowired(required = false) final NotificationDigestService digestService) {
        this.userNotificationService = service;
        this.notificationStreamRegistry = streamRegistry;
        this.filterParser = parser;
        this.categorySummaryService = summaries;
        this.notificationDigestService = digestService;
    }

    /**
     * Backward-compatible constructor when digestService is not explicitly provided.
     *
     * @param service per-user notification use cases.
     * @param streamRegistry open server-sent connections for the bell.
     * @param parser bell filter parser.
     * @param summaries category list builder.
     */
    public UserNotificationController(final UserNotificationService service,
                                      final NotificationStreamRegistry streamRegistry,
                                      final NotificationFilterParser parser,
                                      final NotificationCategorySummaryService summaries) {
        this(service, streamRegistry, parser, summaries, null);
    }

    /**
     * Backward-compatible constructor for testing with service and streamRegistry only.
     *
     * @param service per-user notification use cases.
     * @param streamRegistry open server-sent connections for the bell.
     */
    public UserNotificationController(final UserNotificationService service,
                                      final NotificationStreamRegistry streamRegistry) {
        this(service, streamRegistry, null, null, null);
    }

    /**
     * Returns the unread notification count for the calling user.
     *
     * @param principal identity injected by the gateway.
     * @param organizationId trusted organization context injected by the gateway; absent answers 404.
     * @return unread count.
     */
    @GetMapping("/unread-count")
    @Operation(summary = "Get the unread notification count",
            description = "Reads the bell badge counter for the calling user, backed by a fail-open Redis cache "
                    + "that falls back to the database on a miss or a Redis outage. Chat messages and mentions "
                    + "are not counted: the chat button counts them.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Unread count returned."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION)
    })
    public UnreadCountResponse unreadCount(@AuthenticationPrincipal final GatewayPrincipal principal,
                                           @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                                   required = false) final UUID organizationId) {
        UUID userId = resolveUserId(principal);
        long count = userNotificationService.unreadCount(userId, requireOrganizationId(organizationId));
        return new UnreadCountResponse(count);
    }

    /**
     * Returns an aggregated smart digest of the caller's notifications within a time window.
     *
     * @param principal identity injected by the gateway.
     * @param windowMinutes time window in minutes (default 30).
     * @return consolidated notification digest.
     */
    @GetMapping("/digest")
    @Operation(summary = "Get aggregated notification digest",
            description = "Returns the calling user's notifications consolidated into smart digest groups "
                    + "within a time window (default 30m).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Digest returned."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION)
    })
    public NotificationDigestResponse digest(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @RequestParam(value = "windowMinutes", defaultValue = "30") final int windowMinutes) {
        UUID userId = resolveUserId(principal);
        if (notificationDigestService == null) {
            return new NotificationDigestResponse(java.util.Collections.emptyList(), 0, 0);
        }
        Duration window = Duration.ofMinutes(Math.max(1, windowMinutes));
        return notificationDigestService.getDigest(userId, window);
    }

    /**
     * Lists one page of the caller's notifications, newest first.
     *
     * @param principal identity injected by the gateway.
     * @param page zero-based index. Absent or negative selects zero.
     * @param size page size. Absent or invalid values are normalized.
     * @param limit legacy alias of {@code size}, kept for backward compatibility with clients
     *              written against the original HU wording. Ignored when {@code size} is present.
     * @param filter optional {@code categories}, {@code unreadOnly}, {@code from}, {@code to} and {@code q}.
     * @param organizationId trusted organization context injected by the gateway; absent answers 404.
     * @return the page and its navigation metadata.
     */
    @GetMapping
    @Operation(summary = "List the calling user's notifications",
            description = "Returns one page of the bell history, newest first. Chat messages and mentions "
                    + "(CHAT_MESSAGE_SENT, CHAT_MENTION) are never listed; message requests and group invitations "
                    + "are. `size` defaults to 20 and is "
                    + "clamped to 50; `limit` is accepted as a backward-compatible alias of `size`. Optional "
                    + "filters combine with AND: `categories` (PAL codes MENSAJES, DESAFIOS, NOTAS, "
                    + "SUBASTAS, SISTEMA, COMUNIDAD, or aliases CHAT, CHALLENGES, COURSES, MARKET, SYSTEM, "
                    + "COMMUNITY; "
                    + "repeat the parameter or separate with commas), "
                    + "`unreadOnly`, `from`/`to` (inclusive days, yyyy-MM-dd, Buenos Aires time) and `q` "
                    + "(words, numbers and dates such as 15/10/2026, accent- and case-insensitive; every word must match).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Page returned."),
            @ApiResponse(responseCode = "400", description = "A paging or filter parameter is not valid."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION)
    })
    public UserNotificationsResponse listRecent(@AuthenticationPrincipal final GatewayPrincipal principal,
                                                 @RequestParam(required = false) final Integer page,
                                                 @RequestParam(required = false) final Integer size,
                                                 @RequestParam(required = false) final Integer limit,
                                                 @ParameterObject @ModelAttribute final NotificationFilterQuery filter,
                                                 @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                                         required = false) final UUID organizationId) {
        UUID userId = resolveUserId(principal);
        UUID scopedOrganizationId = requireOrganizationId(organizationId);
        Integer effectiveSize = size != null ? size : limit;
        NotificationFilter parsed = filterParser.parse(filter.effectiveCategories(), filter.unreadOnly(), filter.from(),
                filter.to(), filter.q());
        return userNotificationService.listRecent(userId, scopedOrganizationId, page, effectiveSize, parsed);
    }

    /**
     * Lists the categories the caller has notifications in, with totals, for the bell filter.
     *
     * @param principal identity injected by the gateway.
     * @param organizationId trusted organization context injected by the gateway; absent answers 404.
     * @return categories in filter order.
     */
    @GetMapping("/categories")
    @Operation(summary = "List the caller's notification categories",
            description = "PAL tab codes the caller has at least one notification in: MENSAJES, DESAFIOS, "
                    + "NOTAS, SUBASTAS, SISTEMA, COMUNIDAD, with total and unread counts, "
                    + "in filter order. The frontend translates `notifications.categories.<code>` and falls back to "
                    + "`default_label`.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Categories returned."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION)
    })
    public CategorySummaryResponse categories(@AuthenticationPrincipal final GatewayPrincipal principal,
                                              @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                                      required = false) final UUID organizationId) {
        UUID userId = resolveUserId(principal);
        return new CategorySummaryResponse(
                categorySummaryService.summarize(userId, requireOrganizationId(organizationId)));
    }

    /**
     * Lists active marketplace notifications for the calling user.
     *
     * @param principal identity injected by the gateway.
     * @param page zero-based index. Absent or negative selects zero.
     * @param size page size. Absent or invalid values are normalized.
     * @param unreadOnly true to return only unread trade notifications.
     * @param organizationId trusted organization context injected by the gateway; absent answers 404.
     * @return the page and its navigation metadata.
     */
    @GetMapping("/trades")
    @Operation(summary = "List active trade notifications",
            description = "Returns active marketplace alerts for the calling user. Archived auction alerts are hidden; "
                    + "`unreadOnly=true` restricts the page to unread rows.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Page returned."),
            @ApiResponse(responseCode = "400", description = "`page`, `size` or `unreadOnly` is not valid."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION)
    })
    public UserNotificationsResponse listTrades(@AuthenticationPrincipal final GatewayPrincipal principal,
                                                @RequestParam(required = false) final Integer page,
                                                @RequestParam(required = false) final Integer size,
                                                @RequestParam(defaultValue = "false") final boolean unreadOnly,
                                                @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                                        required = false) final UUID organizationId) {
        UUID userId = resolveUserId(principal);
        return userNotificationService.listTrades(userId, requireOrganizationId(organizationId), page, size,
                unreadOnly);
    }

    /**
     * Opens the caller's live bell stream.
     *
     * @param principal identity injected by the gateway.
     * @param organizationId required trusted organization context injected by the gateway.
     * @return the server-sent event stream for that user.
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Open the live bell stream (SSE)",
            description = "Registers a server-sent-events connection that receives NOTIFICATION_RECEIVED, "
                    + "NOTIFICATION_UPDATED, NOTIFICATION_READ and ALL_NOTIFICATIONS_READ events for the calling user after each "
                    + "change commits.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Stream opened."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION)
    })
    public SseEmitter stream(@AuthenticationPrincipal final GatewayPrincipal principal,
                             @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                     required = false) final UUID organizationId) {
        UUID userId = resolveUserId(principal);
        return notificationStreamRegistry.subscribe(requireOrganizationId(organizationId), userId);
    }

    /**
     * Marks a single notification as read.
     *
     * @param principal identity injected by the gateway.
     * @param notificationId notification identifier.
     * @param organizationId trusted organization context injected by the gateway; absent answers 404.
     */
    @PatchMapping("/{notificationId}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark one notification as read",
            description = "Idempotent: marking an already-read notification again is a no-op. Decrements the "
                    + "unread badge and emits NOTIFICATION_READ only when the flag actually flips.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Marked as read (or already read)."),
            @ApiResponse(responseCode = "400", description = "`notificationId` is not a valid UUID."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION),
            @ApiResponse(responseCode = "404", description = "No such notification exists for this user.")
    })
    public void markAsRead(@AuthenticationPrincipal final GatewayPrincipal principal,
                           @PathVariable final UUID notificationId,
                           @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false)
                           final UUID organizationId) {
        UUID userId = resolveUserId(principal);
        userNotificationService.markAsRead(userId, requireOrganizationId(organizationId), notificationId);
    }

    /**
     * Marks every pending notification of the calling user as read.
     *
     * @param principal identity injected by the gateway.
     * @param organizationId trusted organization context injected by the gateway; absent answers 404.
     */
    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark every pending notification as read",
            description = "Bulk update that resets the unread badge to zero and emits ALL_NOTIFICATIONS_READ.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Every pending notification was marked as read."),
            @ApiResponse(responseCode = NOT_AUTHENTICATED_CODE, description = NOT_AUTHENTICATED_DESCRIPTION),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION)
    })
    public void markAllAsRead(@AuthenticationPrincipal final GatewayPrincipal principal,
                              @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                      required = false) final UUID organizationId) {
        UUID userId = resolveUserId(principal);
        userNotificationService.markAllAsRead(userId, requireOrganizationId(organizationId));
    }

    private UUID requireOrganizationId(final UUID organizationId) {
        // A caller without organization context (a platform account) owns no bell: answer 404, never TUP.
        if (organizationId == null) {
            throw ApiException.userNotificationNotFound();
        }
        return organizationId;
    }

    /**
     * Resolves the caller identifier from the validated {@link GatewayPrincipal}. There is no
     * header fallback: {@code @PreAuthorize} already guarantees an authenticated user principal
     * reaches this point, so a missing or malformed {@code subjectId} is treated the same way as
     * having no identity at all.
     *
     * @param principal identity injected by the gateway.
     * @return resolved user identifier.
     */
    private UUID resolveUserId(final GatewayPrincipal principal) {
        if (principal == null || principal.subjectId() == null) {
            throw ApiException.notAuthenticated();
        }
        try {
            return UUID.fromString(principal.subjectId());
        } catch (IllegalArgumentException exception) {
            throw ApiException.notAuthenticated(exception);
        }
    }
}

