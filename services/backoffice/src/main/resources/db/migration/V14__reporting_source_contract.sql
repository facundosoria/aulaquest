-- S8 (HT01): registry of the read contracts with the source themes.
--
-- One row per theme that owns data the Backoffice reads: which topic, which
-- mechanism, which event types and how far the agreement went. It feeds
-- GET /api/reports/contracts, which joins each row with the live ingestion
-- stats of reporting.ingestion_counter (V15) through IngestionStatsQuery.
--
-- event_types is comma separated and stays NULL while no event name is agreed
-- (the plan only lists the data wanted, e.g. "saldo", not the event names).

CREATE SCHEMA IF NOT EXISTS reporting;

CREATE TABLE reporting.source_contract (
    -- Team that owns the data, e.g. T02 or T03.
    source_team       VARCHAR(50)  PRIMARY KEY,
    -- Human readable name of the theme.
    source_name       VARCHAR(100) NOT NULL,
    -- Topic the events arrive on; NULL while it is not defined.
    topic             VARCHAR(150),
    -- How the theme delivers its data.
    mechanism         VARCHAR(20)  NOT NULL,
    -- Agreed event types, comma separated; NULL while none is agreed.
    event_types       VARCHAR(500),
    -- How far the agreement went.
    contract_status   VARCHAR(20)  NOT NULL,
    -- Version of the agreed contract; NULL while nothing is agreed.
    contract_version  VARCHAR(20),

    CONSTRAINT ck_source_contract_source_team_not_blank CHECK (btrim(source_team) <> ''),
    CONSTRAINT ck_source_contract_mechanism
        CHECK (mechanism IN ('KAFKA', 'REST', 'KAFKA_REST', 'NONE')),
    CONSTRAINT ck_source_contract_status
        CHECK (contract_status IN ('PENDING', 'IN_PROGRESS', 'REQUEST_READY', 'AGREED', 'NO_CONTRACT')),
    -- A theme that sends no data has no topic.
    CONSTRAINT ck_source_contract_none_without_topic CHECK (mechanism <> 'NONE' OR topic IS NULL)
);

INSERT INTO reporting.source_contract
    (source_team, source_name, topic, mechanism, event_types, contract_status, contract_version)
VALUES
    ('T02', 'Cursos',          'courses.lifecycle',    'KAFKA',      'ROSTER_UPDATED,SURVEY_SUBMITTED', 'REQUEST_READY', NULL),
    ('T03', 'Desafios',        'challenges.results',   'KAFKA',      'CHALLENGE_COMPLETED',             'AGREED',        'v1'),
    ('T04', 'Teoricos',        NULL,                   'NONE',       NULL,                              'NO_CONTRACT',   NULL),
    ('T05', 'Practicos',       NULL,                   'KAFKA',      NULL,                              'PENDING',       NULL),
    ('T07', 'Evaluacion LLM',  NULL,                   'KAFKA',      NULL,                              'IN_PROGRESS',   NULL),
    ('T08', 'Banco',           'economy.transactions', 'KAFKA_REST', NULL,                              'AGREED',        'v1'),
    ('T10', 'Roadmap',         'sandbox.events',       'KAFKA',      NULL,                              'IN_PROGRESS',   NULL);
