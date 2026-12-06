-- Rollback: U120__drop_suspended_organization.sql
-- Description: Drops the suspended_organization table V120 created. Run after U121.

DROP TABLE IF EXISTS suspended_organization;
