-- The student chose to start the attempt without items (issue #407). The choice is frozen on the
-- attempt because the reservation can run after the opening request, while a practical
-- workspace is being prepared, and it must still ask Accounting for no items.
ALTER TABLE attempt ADD COLUMN items_declined BOOLEAN NOT NULL DEFAULT FALSE;
