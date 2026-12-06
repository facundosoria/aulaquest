-- Exact HTTP entity-body bytes are retained before dispatch so a transport retry replays
-- the same request. They are private payload and follow the same retention erasure.
ALTER TABLE llm_grading_inferences ADD COLUMN wire_contract_version integer;
ALTER TABLE llm_grading_inferences ADD COLUMN wire_request_body text;
ALTER TABLE llm_grading_inferences ADD COLUMN wire_request_sha256 varchar(64);
ALTER TABLE llm_grading_inferences ADD CONSTRAINT ck_llm_wire_pair
    CHECK ((wire_request_body IS NULL) = (wire_request_sha256 IS NULL));
