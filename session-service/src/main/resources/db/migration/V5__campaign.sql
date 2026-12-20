CREATE TABLE world_revision (
    campaign_id uuid NOT NULL REFERENCES campaign,
    id uuid NOT NULL,
    version bigint NOT NULL CHECK(version>0),
    kind text NOT NULL CHECK(kind IN ('PC','NPC','PLACE')),
    name varchar(120) NOT NULL,
    description text NOT NULL,
    links jsonb NOT NULL,
    PRIMARY KEY(campaign_id,id,version)
);

CREATE TABLE plan_template (
    id uuid PRIMARY KEY,
    campaign_id uuid NOT NULL REFERENCES campaign,
    name varchar(120) NOT NULL,
    scene boolean NOT NULL,
    plan jsonb NOT NULL,
    cards jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX campaign_templates ON plan_template(campaign_id,created_at DESC);
CREATE INDEX campaign_games ON game_session(campaign_id);
CREATE INDEX campaign_events ON journal_entry(at DESC)
    WHERE type IN ('STARTED','NOTE_ADDED','FINISHED');
