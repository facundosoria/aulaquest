package com.utn.socialnotifications.chat.request;

import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.SharedCourseView;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads of the message requests: the recipient's folders, their badges, and what the requester waits
 * for. Every page is completed with two batch reads (names and previews), never one per row.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class MessageRequestQueries {

    /** Message requests. */
    private final MessageRequestRepository requests;

    /** Messages, for the previews. */
    private final ChatMessageRepository messages;

    /** Global directory, for the names. */
    private final DirectoryPersonRepository people;

    /** Course memberships, for the shared-course list. */
    private final CourseMembershipProjectionRepository memberships;

    /**
     * Creates the reads.
     *
     * @param requestRepository message requests.
     * @param messageRepository messages.
     * @param directory global directory.
     * @param courseMemberships course memberships.
     */
    public MessageRequestQueries(final MessageRequestRepository requestRepository,
                                 final ChatMessageRepository messageRepository,
                                 final DirectoryPersonRepository directory,
                                 final CourseMembershipProjectionRepository courseMemberships) {
        this.requests = requestRepository;
        this.messages = messageRepository;
        this.people = directory;
        this.memberships = courseMemberships;
    }

    /**
     * Lists one folder of the caller's pending requests, newest first.
     *
     * @param recipientId caller.
     * @param folder inbox or spam.
     * @param page zero-based page.
     * @param size page size, already capped.
     * @return the page.
     */
    @Transactional(readOnly = true)
    public RequestPage<ReceivedRequestResponse> received(final UUID recipientId, final MessageRequestFolder folder,
                                                         final int page, final int size) {
        final Page<MessageRequest> found = requests.findVisibleToRecipient(recipientId, folder,
                PageRequest.of(page, size));
        final List<UUID> requesterIds = found.getContent().stream().map(MessageRequest::getRequesterId).toList();
        final Map<UUID, DirectoryPerson> names = peopleOf(requesterIds);
        final Map<UUID, String> previews = previewsOf(found.getContent());
        final Map<UUID, List<SharedCourseResponse>> shared = sharedOf(recipientId, requesterIds);
        final List<ReceivedRequestResponse> rows = found.getContent().stream().map(request -> {
            final DirectoryPerson requester = names.get(request.getRequesterId());
            return new ReceivedRequestResponse(request.getId(), request.getChannelId(), request.getRequesterId(),
                    requester == null ? null : requester.fullName(), requester == null ? null : requester.getRole(),
                    previewOf(previews, request.getFirstMessageId()), request.getRequestedAt(), request.getFolder(),
                    shared.getOrDefault(request.getRequesterId(), List.of()));
        }).toList();
        return pageOf(found, rows);
    }

    /**
     * Counts the caller's pending requests per folder.
     *
     * @param recipientId caller.
     * @return the counts.
     */
    @Transactional(readOnly = true)
    public RequestCountsResponse counts(final UUID recipientId) {
        long inbox = 0;
        long spam = 0;
        for (final MessageRequestRepository.FolderCount row : requests.countVisibleToRecipient(recipientId)) {
            if (row.getFolder() == MessageRequestFolder.INBOX) {
                inbox = row.getTotal();
            } else {
                spam = row.getTotal();
            }
        }
        return new RequestCountsResponse(inbox, spam);
    }

    /**
     * Lists the requests the caller sent that nobody accepted, still waiting or declined, newest first.
     *
     * @param requesterId caller.
     * @param page zero-based page.
     * @param size page size, already capped.
     * @return the page.
     */
    @Transactional(readOnly = true)
    public RequestPage<SentRequestResponse> sent(final UUID requesterId, final int page, final int size) {
        final Page<MessageRequest> found = requests.findWaitingFor(requesterId, PageRequest.of(page, size));
        final Map<UUID, DirectoryPerson> names = peopleOf(found.getContent().stream()
                .map(MessageRequest::getRecipientId).toList());
        final Map<UUID, String> previews = previewsOf(found.getContent());
        final List<SentRequestResponse> rows = found.getContent().stream().map(request -> {
            final DirectoryPerson recipient = names.get(request.getRecipientId());
            return new SentRequestResponse(request.getId(), request.getChannelId(), request.getRecipientId(),
                    recipient == null ? null : recipient.fullName(),
                    previewOf(previews, request.getFirstMessageId()), request.getRequestedAt(),
                    request.getStatus());
        }).toList();
        return pageOf(found, rows);
    }

    private Map<UUID, List<SharedCourseResponse>> sharedOf(final UUID recipientId, final List<UUID> requesterIds) {
        if (requesterIds.isEmpty()) {
            return Map.of();
        }
        final Map<UUID, List<SharedCourseResponse>> byPeer = new LinkedHashMap<>();
        for (final SharedCourseView row : memberships.findSharedActiveCourses(recipientId, requesterIds)) {
            byPeer.computeIfAbsent(row.getPeerId(), ignored -> new ArrayList<>()).add(SharedCourseResponse.from(row));
        }
        return byPeer;
    }

    private Map<UUID, DirectoryPerson> peopleOf(final List<UUID> ids) {
        return people.findAllById(ids).stream()
                .collect(Collectors.toMap(DirectoryPerson::getUserId, Function.identity()));
    }

    private static String previewOf(final Map<UUID, String> previews, final UUID messageId) {
        return messageId == null ? null : previews.get(messageId);
    }

    private Map<UUID, String> previewsOf(final List<MessageRequest> page) {
        final List<UUID> ids = page.stream()
                .map(MessageRequest::getFirstMessageId)
                .filter(java.util.Objects::nonNull)
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return messages.findAllById(ids).stream()
                .collect(Collectors.toMap(ChatMessage::getId, ChatMessage::getContent));
    }

    private static <T> RequestPage<T> pageOf(final Page<MessageRequest> found, final List<T> rows) {
        return new RequestPage<>(rows, found.getNumber(), found.getSize(), found.getTotalElements(),
                found.getTotalPages());
    }
}
