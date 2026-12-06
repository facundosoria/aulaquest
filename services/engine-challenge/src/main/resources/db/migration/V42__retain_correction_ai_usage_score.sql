-- Keep the callback AI input available across manual grading transactions without rounding it.
ALTER TABLE attempt ADD COLUMN correction_ai_usage_score NUMERIC;
