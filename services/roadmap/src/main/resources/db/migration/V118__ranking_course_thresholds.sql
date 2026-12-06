ALTER TABLE course_ranking_settings ADD COLUMN max_lost_lives INTEGER DEFAULT 0 NOT NULL CHECK (max_lost_lives >= 0);
ALTER TABLE course_ranking_settings ADD COLUMN promotion_pct INTEGER DEFAULT 100 NOT NULL CHECK (promotion_pct BETWEEN 0 AND 100);
ALTER TABLE course_ranking_settings ADD COLUMN risk_pct INTEGER DEFAULT 100 NOT NULL CHECK (risk_pct BETWEEN 0 AND 100);
