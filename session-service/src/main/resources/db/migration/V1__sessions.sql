CREATE TABLE campaign (
    id uuid PRIMARY KEY,
    name varchar(120) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE game_session (
    id uuid PRIMARY KEY,
    campaign_id uuid NOT NULL REFERENCES campaign,
    title varchar(120) NOT NULL,
    version bigint NOT NULL DEFAULT 1,
    status text NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','ACTIVE','FINISHED')),
    plan jsonb NOT NULL,
    progress jsonb,
    last_seq bigint NOT NULL DEFAULT 0,
    summary text NOT NULL DEFAULT '',
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX one_active ON game_session(status) WHERE status='ACTIVE';
CREATE INDEX recent_sessions ON game_session(updated_at DESC);

CREATE TABLE journal_entry (
    session_id uuid REFERENCES game_session,
    seq bigint,
    at timestamptz NOT NULL DEFAULT now(),
    page_id uuid,
    type text NOT NULL,
    payload jsonb NOT NULL,
    PRIMARY KEY(session_id,seq)
);

CREATE TABLE request_result (
    key uuid PRIMARY KEY,
    fingerprint text NOT NULL,
    response jsonb
);
