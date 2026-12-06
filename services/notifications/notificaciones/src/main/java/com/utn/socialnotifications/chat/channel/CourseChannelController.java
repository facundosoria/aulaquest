package com.utn.socialnotifications.chat.channel;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.time.Instant;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read endpoints of the course group channel (HU3/1, T06).
 *
 * <p>Both live under {@code /api/notifications/chat}, the namespace of the chat module, and take the caller from
 * the gateway header, so a non-member is refused with 403 without ever seeing the history.</p>
 */
@RestController
@RequestMapping({ "${app.chat.api-path:/api/notifications/chat}", "/api/chat" })
@SuppressWarnings("PMD.CommentSize")
public class CourseChannelController {

    /** Permission required for person-facing channel metadata and history reads. */
    private static final String HISTORY_PERMISSION = "notifications.chat-history.read";

    /** Page size the story fixes. */
    private static final int DEFAULT_PAGE_SIZE = 50;

    /** Largest page a caller may ask for. */
    private static final int MAX_PAGE_SIZE = 50;

    /** Largest page around a message: 15 before, the message and 15 after (HU3/16). */
    private static final int MAX_AROUND_SIZE = 31;

    /** Channel reads. */
    private final CourseChannelService channelService;

    /** Hides channels and courses owned by another organization. */
    private final OrganizationResourceGuard organizationGuard;

    /**
     * Creates the controller.
     *
     * @param service channel reads.
     */
    public CourseChannelController(final CourseChannelService service) {
        this(service, new OrganizationResourceGuard());
    }

    /**
     * Creates the controller with organization-aware reads.
     *
     * @param service channel reads.
     * @param resourceGuard organization resource guard.
     */
    @Autowired
    public CourseChannelController(final CourseChannelService service,
                                  final OrganizationResourceGuard resourceGuard) {
        this.channelService = service;
        this.organizationGuard = resourceGuard;
    }

    /**
     * Returns the metadata and state of a course's group channel.
     *
     * @param courseId course (cohort) identifier.
     * @param userId caller, from the gateway header.
     * @return the channel metadata.
     */
    @GetMapping("/courses/{courseId}/channel")
    @RequirePermission(value = HISTORY_PERMISSION,
            legacyRoles = {"PROFESSOR", "STUDENT", "TEACHER"})
    public CourseChannelResponse channel(@PathVariable("courseId") final UUID courseId,
                                         @RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        organizationGuard.requireCourse(courseId);
        return channelService.metadata(courseId, userId);
    }

    /**
     * Returns a page of a channel's message history, newest first.
     *
     * @param channelId channel identifier.
     * @param userId caller, from the gateway header.
     * @param userRoles roles held by the caller from gateway header.
     * @param cursor only messages older than this instant, omitted for the first page.
     * @param around message to centre the page on instead of the newest lines (HU3/16); the cursor is
     *               then ignored.
     * @param size page size, capped at the story's limit: 50, or 31 around a message.
     * @return the page.
     */
    @GetMapping("/channels/{channelId}/messages")
    @RequirePermission(value = HISTORY_PERMISSION,
            legacyRoles = {"PROFESSOR", "STUDENT", "TEACHER"})
    @Operation(summary = "Channel history, or the page around one message")
    @ApiResponse(responseCode = "200", description = "Newest first. With around, a page of up to 31 lines centred on"
            + " that message: up to 15 older, the message and up to 15 newer.",
            content = @Content(schema = @Schema(implementation = ChannelMessagePage.class)))
    @ApiResponse(responseCode = "404", description = "Only with around: the message does not exist, is not a"
            + " visible line of this channel, or is not visible to the caller.",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(ref = "#/components/schemas/Problem")))
    public ChannelMessagePage history(
            @PathVariable("channelId") final UUID channelId,
            @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) final String userRoles,
            @RequestParam(name = "cursor", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) final Instant cursor,
            @Parameter(description = "Message id (UUID) to centre the page on instead of the newest lines; cursor is"
                    + " then ignored and size is capped at 31 (HU3/16). Unknown or foreign message: 404.")
            @RequestParam(name = "around", required = false) final UUID around,
            @RequestParam(name = "size", defaultValue = "" + DEFAULT_PAGE_SIZE) final int size) {
        organizationGuard.requireChannel(channelId);
        if (around != null) {
            return channelService.around(channelId, userId, userRoles, around,
                    Math.max(1, Math.min(size, MAX_AROUND_SIZE)));
        }
        final int pageSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        return channelService.history(channelId, userId, userRoles, cursor, pageSize);
    }
}
