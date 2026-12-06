-- Keep ambiguous practical correction failures pending without assigning a score.
ALTER TABLE attempt ADD COLUMN practical_review_reason VARCHAR(30);
