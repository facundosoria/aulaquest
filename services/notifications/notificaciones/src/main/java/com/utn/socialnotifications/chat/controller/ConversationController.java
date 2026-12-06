package com.utn.socialnotifications.chat.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.conversation.ActorMismatchException;
import com.utn.socialnotifications.chat.conversation.ConversationBodies;
import com.utn.socialnotifications.chat.conversation.ConversationOffer;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.Person;
import com.utn.socialnotifications.chat.dto.ConversationPage;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.dto.DirectoryRequest;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.eligibility.EligibilityResponse;
import com.utn.socialnotifications.chat.eligibility.EligibilityService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.chat.service.ConversationService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Rooms and directory. Gaby posts messages, Alejo delivers them.
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}")
@SuppressWarnings("PMD.CommentSize")
public class ConversationController {

    /** Permission of the routes a chat user calls; admins and gestores do not hold it. */
    private static final String CHAT_USE = "notifications.chat.use";

    /** Legacy student role. */
    private static final String STUDENT = "STUDENT";

    /** Legacy professor role. */
    private static final String PROFESSOR = "PROFESSOR";

    /** Legacy teacher role. */
    private static final String TEACHER = "TEACHER";

    /** Default page size for conversation listings. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** Maximum allowed page size for conversation listings. */
    public static final int MAX_PAGE_SIZE = 100;

    /** Conversation use cases. */
    private final ConversationService conversationService;

    /** Student-pair eligibility, from the local roster. */
    private final EligibilityService eligibilityService;

    /**
     * Creates the controller.
     *
     * @param service conversation use cases.
     * @param eligibility student-pair eligibility.
     */
    public ConversationController(final ConversationService service, final EligibilityService eligibility) {
        this.conversationService = service;
        this.eligibilityService = eligibility;
    }

    /**
     * Opens a direct room or returns the visible one that already exists.
     *
     * @param request actor, peer and optional course.
     * @param userId caller, from the gateway header. It must be the actor.
     * @param organizationId organization context injected by the gateway; absent answers 404.
     * @return the room.
     */
    @PostMapping("/conversations")
    @RequirePermission(value = CHAT_USE, legacyRoles = {STUDENT, PROFESSOR, TEACHER})
    public ConversationResponse open(@Valid @RequestBody final OpenConversationRequest request,
                                     @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                     @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false)
                                     final UUID organizationId) {
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }
        Person actor = ConversationBodies.person(request.actor(), "actor");
        ensureCallerMatchesActor(userId, actor.id());
        Person peer = ConversationBodies.person(request.peer(), "peer");
        if (actor.role() == ParticipantRole.ADMIN) {
            return conversationService.openSupport(actor, peer, request.reason(), organizationId);
        }
        if (actor.role() == ParticipantRole.STUDENT && peer.role() == ParticipantRole.STUDENT) {
            return conversationService.open(actor, peer, eligibilityService.requireShared(actor.id(), peer.id()),
                    organizationId);
        }
        return conversationService.open(actor, peer, ConversationBodies.course(request.course()), request.reason(),
                organizationId);
    }

    /**
     * Lists rooms the user can still see with pagination.
     *
     * @param userId user identifier.
     * @param page zero-based page index.
     * @param size page size, capped at {@value #MAX_PAGE_SIZE}.
     * @return one page of visible rooms.
     */
    @GetMapping("/conversations")
    @RequirePermission(value = CHAT_USE, legacyRoles = {STUDENT, PROFESSOR, TEACHER})
    public ConversationPage list(
            @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
            @RequestParam(name = "page", defaultValue = "0") final int page,
            @RequestParam(name = "size", defaultValue = "" + DEFAULT_PAGE_SIZE) final int size) {
        final int normalizedPage = Math.max(0, page);
        final int normalizedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        return conversationService.list(userId, normalizedPage, normalizedSize);
    }

    /**
     * Access of one user. The caller is the gateway identity header, and must be a member.
     *
     * @param roomId room identifier.
     * @param userId caller, from the gateway header.
     * @return the room, with canWrite for that user.
     */
    @GetMapping("/conversations/{roomId}/access")
    @RequirePermission(value = CHAT_USE, legacyRoles = {STUDENT, PROFESSOR, TEACHER})
    public ConversationResponse access(@PathVariable("roomId") final UUID roomId,
                                       @RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return conversationService.memberAccess(roomId, userId);
    }

    /**
     * Members of a room. The caller must be a member.
     *
     * @param roomId room identifier.
     * @param userId caller, from the gateway header.
     * @return member identifiers.
     */
    @GetMapping("/conversations/{roomId}/members")
    @RequirePermission(value = CHAT_USE, legacyRoles = {STUDENT, PROFESSOR, TEACHER})
    public List<UUID> members(@PathVariable("roomId") final UUID roomId,
                              @RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return conversationService.members(roomId, userId);
    }

    /**
     * Who the actor may start a conversation with. Does not create rooms.
     *
     * @param request actor, people and courses.
     * @param userId caller, from the gateway identity header. It must match the actor.
     * @return offers.
     */
    @PostMapping("/directory")
    @RequirePermission(value = CHAT_USE, legacyRoles = {STUDENT, PROFESSOR, TEACHER})
    public List<ConversationOffer> directory(
            @Valid @RequestBody final DirectoryRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        final UUID actorId = request.actor() != null ? request.actor().id() : null;
        ensureCallerMatchesActor(userId, actorId);
        Person actor = ConversationBodies.person(request.actor(), "actor");
        List<ConversationOffer> offers = conversationService.directory(
                actor,
                ConversationBodies.people(request.people()),
                ConversationBodies.courses(request.courses()));
        return eligibilityService.filterClassmates(actor, ConversationBodies.people(request.people()), offers);
    }

    /**
     * Whether the caller shares an active cohort with another student.
     *
     * @param userId caller, from the gateway.
     * @param recipientId the other student.
     * @return eligible and the shared cohort, when there is one.
     */
    @GetMapping("/eligibility/{recipientId}")
    @RequirePermission(value = CHAT_USE, legacyRoles = {STUDENT, PROFESSOR, TEACHER})
    public EligibilityResponse eligibility(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                           @PathVariable("recipientId") final UUID recipientId) {
        return eligibilityService.check(userId, recipientId);
    }

    private static void ensureCallerMatchesActor(final UUID callerId, final UUID actorId) {
        if (actorId == null || !callerId.equals(actorId)) {
            throw new ActorMismatchException();
        }
    }
}
