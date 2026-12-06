package com.utn.socialnotifications.chat.moderation.history.repository;

import com.utn.socialnotifications.chat.incident.model.ChatIncident;
import com.utn.socialnotifications.chat.moderation.history.ModerationHistoryFilter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Reads the incidents a backoffice selection asks for (HU 3/20 - T01).
 *
 * <p>Kept apart from {@code ChatIncidentRepository}, which answers the questions the moderation
 * flow asks while an incident is being opened and resolved. This one answers the single question
 * the history asks, and it is not a Spring Data interface because the four optional criteria cannot
 * be expressed as derived queries without writing a method per combination.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface ModerationHistoryRepository {

    /**
     * Reads the page of incidents a selection matches, newest first.
     *
     * @param filter criteria to narrow by; every absent criterion widens the selection.
     * @param pageable page to read and its size.
     * @return the matching incidents, newest first, with the total the selection matches.
     */
    Page<ChatIncident> search(ModerationHistoryFilter filter, Pageable pageable);
}
