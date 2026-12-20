CREATE TABLE card (
    id uuid PRIMARY KEY,
    version bigint NOT NULL DEFAULT 1,
    revision integer NOT NULL DEFAULT 1,
    archived boolean NOT NULL DEFAULT false
);

CREATE TABLE card_revision (
    id uuid NOT NULL REFERENCES card(id),
    revision integer NOT NULL,
    data jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(id,revision)
);

ALTER TABLE card ADD FOREIGN KEY (id,revision) REFERENCES card_revision
    DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE card_request (
    request_id uuid PRIMARY KEY,
    fingerprint text NOT NULL,
    result jsonb
);
