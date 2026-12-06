-- V169: lock table of ShedLock. With more than one replica every @Scheduled task (outbox
-- publisher, read model projection, alert evaluation, export cleanup) used to run on all of them.
-- A task takes its row (name) until lock_until; the other replicas skip that run. The table is not
-- scoped by organization: a lock guards a task of the whole service, not the data of a tenant.

CREATE TABLE administration.shedlock (
    name       VARCHAR(64)  NOT NULL,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL,
    locked_by  VARCHAR(255) NOT NULL,
    CONSTRAINT pk_shedlock PRIMARY KEY (name)
);

COMMENT ON TABLE administration.shedlock IS
    'ShedLock rows: one per scheduled task, held by the replica that is running it.';
