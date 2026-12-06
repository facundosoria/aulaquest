CREATE TABLE dynamic_parameter (
    scope VARCHAR(36) NOT NULL,
    param_key VARCHAR(200) NOT NULL,
    value_json TEXT NOT NULL,
    revision INTEGER NOT NULL CHECK (revision > 0),
    PRIMARY KEY (scope, param_key)
);
