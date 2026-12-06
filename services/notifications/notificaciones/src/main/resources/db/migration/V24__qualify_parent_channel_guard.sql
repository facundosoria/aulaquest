-- The parent-channel guard of V1 reads chat_message from inside a PL/pgSQL function, unqualified.
-- A function body resolves its names against the search_path of whoever calls it, and the
-- application does not set one: Hibernate qualifies its own statements with the schema, so an INSERT
-- lands on chat.chat_message correctly, and then the trigger cannot find chat_message at all. Every
-- send fails with "relation chat_message does not exist", raised from inside the function.
--
-- Nothing caught this before because the only tests that have the triggers connect with
-- currentSchema=chat on the URL, which puts the schema on the search_path and hides it. The
-- two-instance integration test of #4965 and #5473 connects the way the application does, and found
-- it on the first insert.
--
-- Pinning the search_path on the function is the fix rather than schema-qualifying the body: it
-- holds for every caller, including psql and any other client, and it keeps working if the schema is
-- renamed through CHAT_DB_SCHEMA, because Flyway writes its own default schema in here.
ALTER FUNCTION chat_guard_message_parent_channel() SET search_path = "${flyway:defaultSchema}", pg_temp;

-- The immutability guard of V1 only reads NEW and OLD, so it never needed the search_path. Pinned
-- anyway: the next column it has to look up would fail the same way, and silently only in
-- production.
ALTER FUNCTION chat_guard_message_immutable_columns() SET search_path = "${flyway:defaultSchema}", pg_temp;
