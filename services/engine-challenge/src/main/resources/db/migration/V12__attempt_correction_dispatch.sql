-- Track successful correction dispatch so failed deliveries can be retried safely.
ALTER TABLE attempt ADD COLUMN correction_dispatched_at TIMESTAMP;
