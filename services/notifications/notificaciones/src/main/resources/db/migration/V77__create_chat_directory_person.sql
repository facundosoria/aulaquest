-- Migration: V77__create_chat_directory_person.sql
-- Description: Local copy of the people the global chat directory lists (all students and professors).
--
-- The chat no longer lives inside a course: the directory lists every registered student and
-- professor, filtered by course or searched by name. Asking tpi-users on every keystroke would tie
-- the chat to its availability, so this table keeps what the directory shows. It is filled by a
-- reconciliation against GET /api/users/active-ids + POST /api/users/by-ids and kept current by the
-- users.events consumer. Users stays the owner of the data; rows here are never edited by hand.

CREATE TABLE chat_directory_person (
    user_id UUID PRIMARY KEY,
    first_names VARCHAR(200),
    last_names VARCHAR(200),
    -- "first last" in lower case, without accents or punctuation: what the search matches.
    search_text VARCHAR(401) NOT NULL,
    -- "last first", normalized the same way: what the list is ordered by.
    sort_name VARCHAR(401) NOT NULL,
    -- Platform role as Users reports it (STUDENT, PROFESSOR, ADMIN...). Only students and
    -- professors are listed; the rest is kept so a role change is not lost.
    role VARCHAR(30) NOT NULL,
    -- Account state as Users reports it. Only ACTIVE accounts are listed.
    account_status VARCHAR(30) NOT NULL,
    -- Last time Users confirmed this row. The reconciliation marks INACTIVE what it did not see.
    synced_at TIMESTAMP WITH TIME ZONE NOT NULL
);

-- The directory always filters by state and role and orders by name.
CREATE INDEX idx_chat_directory_person_listing
    ON chat_directory_person (account_status, role, sort_name, user_id);

-- The reconciliation looks for the rows it did not refresh in the current pass.
CREATE INDEX idx_chat_directory_person_synced_at
    ON chat_directory_person (synced_at);
