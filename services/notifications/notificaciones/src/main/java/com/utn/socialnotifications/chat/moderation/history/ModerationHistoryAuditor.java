package com.utn.socialnotifications.chat.moderation.history;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Leaves a trace of every reading of the moderation history (HU 3/20 - T03).
 *
 * <p>It records who asked, with which roles, what they narrowed by and how many records came back.
 * It never records what they read: the read model carries no message text, and a log is the last
 * place a story that calls that text sensitive would want it to appear.</p>
 *
 * <p>The trace is a log line, following {@code SECURITY.RETENTION} in
 * {@code CourseRetainedIncidentServiceImpl}. Whether a query also deserves a row of its own is the
 * open point the story marks "a confirmar": the one audit table that exists,
 * {@code chat_incident_access_audit}, records a view of the retained content of a single incident,
 * which is a different act from listing a page that holds none.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class ModerationHistoryAuditor {

    /** Where the trace goes. */
    private static final Logger LOG = LoggerFactory.getLogger(ModerationHistoryAuditor.class);

    /**
     * Records one reading of the history.
     *
     * @param readerId caller that read it, may be {@code null} when no identity travelled.
     * @param roles roles the caller presented.
     * @param filter selection the caller asked for.
     * @param returned how many records the page carried.
     */
    public void recordQuery(final UUID readerId, final String roles,
                            final ModerationHistoryFilter filter, final long returned) {
        LOG.info("SECURITY.MODERATION_HISTORY: User {} (roles: {}) read the moderation history "
                        + "[course={}, user={}, from={}, to={}] and received {} records",
                readerId, roles, filter.courseId(), filter.userId(), filter.from(), filter.to(), returned);
    }
}
