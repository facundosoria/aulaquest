CREATE SCHEMA administration;
-- Non-empty schema lets Flyway baseline earlier migrations for focused V178 tests.
CREATE TABLE administration.audit_test_baseline (id INTEGER PRIMARY KEY);
