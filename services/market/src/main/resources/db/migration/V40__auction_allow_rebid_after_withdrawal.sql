-- A professor may let a student who withdrew a bid bid again in the same auction. Chosen at creation, false by
-- default (the withdrawal keeps excluding the student) and immutable once the auction opened (entity guard).
ALTER TABLE auctions ADD COLUMN allow_rebid_after_withdrawal BOOLEAN NOT NULL DEFAULT FALSE;
