CREATE TABLE administration.parameter_catalog_producer (
    owner_microservice VARCHAR(50) NOT NULL,
    producer VARCHAR(100) NOT NULL,
    PRIMARY KEY (owner_microservice, producer)
);

INSERT INTO administration.parameter_catalog_producer (owner_microservice, producer) VALUES
    ('T01_USERS', 'tema-01-users-service'),
    ('T02_COURSES', 'tema-02-cursos'),
    ('T02_COURSES', 'tema-02-cursos-matricula'),
    ('T03_CHALLENGES', 'tema-03-challenges-service'),
    ('T05_PRACTICES', 'tema-05-practical-challenge-service'),
    ('T07_LLM', 'tema-07-llm-service'),
    ('T08_BANK', 'tema-08-accounting-service'),
    ('T09_MARKET', 'tema-09-market-service'),
    ('T10_ROADMAP', 'tema-10-roadmap-service');

CREATE TABLE administration.parameter_capability (
    owner_microservice VARCHAR(50) NOT NULL,
    param_key VARCHAR(50) NOT NULL,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    parameter_type VARCHAR(20) NOT NULL,
    value_type VARCHAR(20) NOT NULL,
    default_value JSONB NOT NULL,
    validation_rules JSONB,
    readiness VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    drift BOOLEAN NOT NULL DEFAULT FALSE,
    catalog_version BIGINT NOT NULL,
    PRIMARY KEY (owner_microservice, param_key),
    CONSTRAINT parameter_capability_readiness_check CHECK (readiness IN ('READY', 'PLANNED')),
    CONSTRAINT parameter_capability_status_check CHECK (status IN ('OFFERED', 'DEPRECATED'))
);

CREATE TABLE administration.parameter_catalog_snapshot (
    owner_microservice VARCHAR(50) PRIMARY KEY,
    catalog_version BIGINT NOT NULL,
    rejected JSONB NOT NULL DEFAULT '[]'::jsonb
);

ALTER TABLE administration.parameter_definition
    ADD COLUMN origin VARCHAR(20) NOT NULL DEFAULT 'MANUAL';

ALTER TABLE administration.parameter_definition
    ADD CONSTRAINT parameter_definition_origin_check CHECK (origin IN ('DECLARED', 'MANUAL'));
