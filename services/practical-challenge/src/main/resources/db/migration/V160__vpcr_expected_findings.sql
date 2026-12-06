CREATE TABLE vpcr_expected_finding (
    id UUID PRIMARY KEY,
    version_id UUID NOT NULL,
    title VARCHAR(255) NOT NULL,
    severity VARCHAR(32) NOT NULL,
    file_path VARCHAR(512) NOT NULL,
    explanation TEXT,
    CONSTRAINT fk_vpcr_expected_finding_version
        FOREIGN KEY (version_id) REFERENCES vpcr_content_version(id),
    CONSTRAINT ck_vpcr_expected_finding_severity
        CHECK (severity IN ('BLOCKER', 'MAJOR', 'MINOR', 'SUGGESTION'))
);

CREATE TABLE vpcr_expected_finding_anchor (
    id UUID PRIMARY KEY,
    finding_id UUID NOT NULL,
    position INTEGER NOT NULL,
    side VARCHAR(8) NOT NULL,
    start_line INTEGER NOT NULL,
    end_line INTEGER NOT NULL,
    diff_hash VARCHAR(100) NOT NULL,
    fingerprint VARCHAR(100) NOT NULL,
    stale BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT fk_vpcr_expected_anchor_finding
        FOREIGN KEY (finding_id) REFERENCES vpcr_expected_finding(id),
    CONSTRAINT uq_vpcr_expected_anchor_range
        UNIQUE (finding_id, side, start_line, end_line),
    CONSTRAINT ck_vpcr_expected_anchor_lines CHECK (end_line >= start_line),
    CONSTRAINT ck_vpcr_expected_anchor_side CHECK (side IN ('OLD', 'NEW'))
);

CREATE INDEX ix_vpcr_expected_finding_version
    ON vpcr_expected_finding(version_id);

CREATE INDEX ix_vpcr_expected_anchor_finding
    ON vpcr_expected_finding_anchor(finding_id);
