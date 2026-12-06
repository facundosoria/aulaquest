-- Migration: V80__index_moderation_history_queries.sql
-- Description: Indexes the filters and the order of the backoffice moderation history (HU3/20, T05).

-- The history narrows by course and by a half-open range on opened_at, and always returns the page
-- ordered by (opened_at DESC, id DESC). idx_chat_incident_course_status answers the course alone and
-- leaves the ordering to a sort afterwards; this one answers the predicate and the order together,
-- so a page is the first rows of an index scan instead of a sort over the whole course.
CREATE INDEX IF NOT EXISTS idx_chat_incident_course_opened_at
    ON chat_incident (course_id, opened_at DESC, id DESC);

-- The same page with no course filter, which is the default read: the newest incidents of the
-- platform. Without this one that read has nothing to walk and sorts every incident to return 50.
CREATE INDEX IF NOT EXISTS idx_chat_incident_opened_at
    ON chat_incident (opened_at DESC, id DESC);

-- The user filter reaches the author through the originating message. chat_message is indexed by
-- channel and by parent, never by author, so the planner could only get there by scanning the
-- table. It matters most when the author is the selective filter and no course narrows the read.
CREATE INDEX IF NOT EXISTS idx_chat_message_author
    ON chat_message (author_id);
