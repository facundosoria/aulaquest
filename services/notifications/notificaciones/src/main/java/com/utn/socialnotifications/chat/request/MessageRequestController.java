package com.utn.socialnotifications.chat.request;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Writing to anybody of the global directory, and the message requests that guard the first contact.
 *
 * <p>Only students and professors talk in the chat. The caller comes from the gateway identity
 * header.</p>
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/requests")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR"})
@SuppressWarnings("PMD.CommentSize")
public class MessageRequestController {

    /** Default page size. */
    static final int DEFAULT_PAGE_SIZE = 20;

    /** Largest page a caller may ask for. */
    static final int MAX_PAGE_SIZE = 50;

    /** Authority of a professor. */
    private static final String PROFESSOR_AUTHORITY = "ROLE_PROFESSOR";

    /** Writes and decisions. */
    private final MessageRequestService service;

    /** Reads. */
    private final MessageRequestQueries queries;

    /**
     * Creates the controller.
     *
     * @param requestService writes and decisions.
     * @param requestQueries reads.
     */
    public MessageRequestController(final MessageRequestService requestService,
                                    final MessageRequestQueries requestQueries) {
        this.service = requestService;
        this.queries = requestQueries;
    }

    /**
     * Writes to a person. The first time, it sends a request with this message; once accepted, it is
     * a plain message of the room; writing back to somebody who asked first accepts their request.
     *
     * @param userId caller, from the gateway header.
     * @param body recipient and text.
     * @param authentication caller's authentication, for their role.
     * @return the room, its request and the stored message.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MessageRequestOutcome write(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                       @RequestBody final WriteToPersonRequest body,
                                       final Authentication authentication) {
        if (body == null || body.recipientId() == null) {
            throw InvalidChatRequestException.required("recipient_id");
        }
        return service.write(userId, roleOf(authentication), body.recipientId(), body.content(),
                body.clientMessageId());
    }

    /**
     * Lists the caller's pending requests of one folder, newest first.
     *
     * @param userId caller, from the gateway header.
     * @param folder {@code inbox} (people who share a course) or {@code spam} (everybody else).
     * @param page zero-based page index.
     * @param size page size, at most {@value #MAX_PAGE_SIZE}.
     * @return one page of requests.
     */
    @GetMapping
    public RequestPage<ReceivedRequestResponse> received(
            @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
            @RequestParam(name = "folder", defaultValue = "inbox") final String folder,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "" + DEFAULT_PAGE_SIZE) final int size) {
        return queries.received(userId, folderOf(folder), Math.max(0, page), capped(size));
    }

    /**
     * Counts the caller's pending requests per folder, for the badges.
     *
     * @param userId caller, from the gateway header.
     * @return the counts.
     */
    @GetMapping("/count")
    public RequestCountsResponse count(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return queries.counts(userId);
    }

    /**
     * Lists the requests the caller sent that nobody accepted, each with its status (pending or declined).
     *
     * @param userId caller, from the gateway header.
     * @param page zero-based page index.
     * @param size page size, at most {@value #MAX_PAGE_SIZE}.
     * @return one page of requests.
     */
    @GetMapping("/sent")
    public RequestPage<SentRequestResponse> sent(
            @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "" + DEFAULT_PAGE_SIZE) final int size) {
        return queries.sent(userId, Math.max(0, page), capped(size));
    }

    /**
     * Accepts a request: the caller joins the room and both may write.
     *
     * @param userId caller, from the gateway header; must be the recipient.
     * @param requestId request identifier.
     * @return the room and its request.
     */
    @PostMapping("/{requestId}/accept")
    public MessageRequestOutcome accept(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                        @PathVariable("requestId") final UUID requestId) {
        return service.accept(userId, requestId);
    }

    /**
     * Declines a request. The requester is not told.
     *
     * @param userId caller, from the gateway header; must be the recipient.
     * @param requestId request identifier.
     */
    @PostMapping("/{requestId}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                        @PathVariable("requestId") final UUID requestId) {
        service.decline(userId, requestId);
    }

    private static ParticipantRole roleOf(final Authentication authentication) {
        final boolean professor = authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(PROFESSOR_AUTHORITY::equals);
        return professor ? ParticipantRole.PROFESSOR : ParticipantRole.STUDENT;
    }

    private static MessageRequestFolder folderOf(final String folder) {
        return switch (folder.trim().toLowerCase(Locale.ROOT)) {
            case "inbox" -> MessageRequestFolder.INBOX;
            case "spam" -> MessageRequestFolder.SPAM;
            default -> throw new InvalidChatRequestException("folder",
                    NotificationsErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("allowed", List.of("inbox", "spam")), "Field 'folder' must be 'inbox' or 'spam'.");
        };
    }

    private static int capped(final int size) {
        return Math.max(1, Math.min(size, MAX_PAGE_SIZE));
    }
}
