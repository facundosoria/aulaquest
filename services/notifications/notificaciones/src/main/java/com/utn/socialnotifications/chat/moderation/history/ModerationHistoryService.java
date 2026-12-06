package com.utn.socialnotifications.chat.moderation.history;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.moderation.history.repository.ModerationHistoryRepository;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.repository.ChatModerationIncidentRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Assembles the unified moderation history a backoffice reader asks for (HU 3/20 - T01).
 *
 * <p>The selection is resolved in the database, on the incident table alone, and only then is the
 * page decorated: the author, the filter verdict and the appeal are looked up for the identifiers
 * the page already holds. That order matters. Narrowing a page that has already been limited would
 * silently drop matching history, while decorating one costs three bounded lookups over at most a
 * page worth of identifiers.</p>
 *
 * <p>Nothing here writes. The history is a read of rows other flows own, which is also why it
 * copies nothing into a table of its own.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ModerationHistoryService {

    /** Largest page the history will serve, whatever a caller asks for. */
    public static final int MAX_PAGE_SIZE = 50;

    /** Incidents the selection matches. */
    private final ModerationHistoryRepository historyRepository;

    /** Messages, read for the author of each incident. */
    private final ChatMessageRepository messageRepository;

    /** Filter verdicts, read for the category of each incident. */
    private final ChatModerationIncidentRepository moderationIncidentRepository;

    /**
     * Creates the service.
     *
     * @param historyRepo incidents the selection matches.
     * @param messageRepo messages the incidents originated from.
     * @param moderationIncidentRepo filter verdicts recorded for those messages.
     */
    public ModerationHistoryService(final ModerationHistoryRepository historyRepo,
                                    final ChatMessageRepository messageRepo,
                                    final ChatModerationIncidentRepository moderationIncidentRepo) {
        this.historyRepository = Objects.requireNonNull(historyRepo);
        this.messageRepository = Objects.requireNonNull(messageRepo);
        this.moderationIncidentRepository = Objects.requireNonNull(moderationIncidentRepo);
    }

    /**
     * Reads the page of history a selection matches, newest first.
     *
     * @param filter criteria to narrow by; every absent criterion widens the selection.
     * @param pageable page to read and its size, capped at {@value #MAX_PAGE_SIZE}.
     * @return the matching history rows, newest first.
     */
    @Transactional(readOnly = true)
    public Page<ModerationHistoryEntry> search(final ModerationHistoryFilter filter, final Pageable pageable) {
        final Pageable bounded = bound(pageable);
        final Page<ChatIncident> incidents = historyRepository.search(filter, bounded);

        final List<UUID> messageIds = incidents.getContent().stream()
                .map(ChatIncident::getOriginMessageId)
                .distinct()
                .toList();

        final Map<UUID, UUID> authors = messageRepository.findAllById(messageIds).stream()
                .collect(Collectors.toMap(ChatMessage::getId, ChatMessage::getAuthorId, (first, second) -> first));
        final Map<UUID, ChatModerationIncident> verdicts = moderationIncidentRepository.findByMessageIdIn(messageIds)
                .stream()
                .collect(Collectors.toMap(ChatModerationIncident::getMessageId, Function.identity(),
                        (first, second) -> first));

        return incidents.map(incident -> entry(incident, authors, verdicts));
    }

    /**
     * Caps a requested page at {@value #MAX_PAGE_SIZE}, keeping the page number and the sort.
     *
     * @param pageable page a caller asked for.
     * @return the same page when it is small enough, a capped one otherwise.
     */
    private Pageable bound(final Pageable pageable) {
        if (pageable.getPageSize() <= MAX_PAGE_SIZE) {
            return pageable;
        }
        return PageRequest.of(pageable.getPageNumber(), MAX_PAGE_SIZE, pageable.getSort());
    }

    /**
     * Builds one history row out of the incident and what was found for its message.
     *
     * @param incident incident the row reports.
     * @param authors author of each message on the page.
     * @param verdicts filter verdict recorded for each message on the page.
     * @return the assembled row.
     */
    private ModerationHistoryEntry entry(final ChatIncident incident,
                                         final Map<UUID, UUID> authors,
                                         final Map<UUID, ChatModerationIncident> verdicts) {
        final UUID messageId = incident.getOriginMessageId();
        final ChatModerationIncident verdict = verdicts.get(messageId);

        return new ModerationHistoryEntry(
                incident.getId(),
                incident.getCourseId(),
                incident.getChannelId(),
                messageId,
                authors.get(messageId),
                incident.getReason(),
                incident.getStatus(),
                incident.getSeverity(),
                verdict == null ? null : verdict.getCategory(),
                incident.getOpenedAt());
    }
}
