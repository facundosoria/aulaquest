-- #462: course section Roadmap reports when the attempt opens, frozen on the attempt so a resumed
-- PROVISIONING opening sends Tema 05 the same value without asking the gate again.
-- NULL means Roadmap reported none (and every attempt that existed before this column).
ALTER TABLE attempt ADD COLUMN course_section_id UUID NULL;
