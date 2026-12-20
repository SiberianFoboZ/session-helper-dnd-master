CREATE TABLE quest_revision (
    campaign_id uuid NOT NULL REFERENCES campaign,
    id uuid NOT NULL,
    version bigint NOT NULL CHECK(version>0),
    session_id uuid REFERENCES game_session,
    recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    data jsonb NOT NULL,
    PRIMARY KEY(campaign_id,id,version)
);
CREATE INDEX session_quests ON quest_revision(session_id,id,version DESC);
CREATE INDEX last_finished_game ON game_session(campaign_id,updated_at DESC) WHERE status='FINISHED';
