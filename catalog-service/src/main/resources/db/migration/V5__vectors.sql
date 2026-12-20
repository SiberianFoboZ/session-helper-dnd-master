CREATE TABLE rule_vector (
    id text NOT NULL,
    locale text NOT NULL,
    revision integer NOT NULL,
    model text NOT NULL,
    embedding bytea NOT NULL,
    PRIMARY KEY(id,locale,revision,model),
    FOREIGN KEY(id,locale,revision) REFERENCES rule_revision
);
