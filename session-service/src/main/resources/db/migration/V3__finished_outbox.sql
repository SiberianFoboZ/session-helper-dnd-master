CREATE TABLE finished_outbox (
    session_id uuid PRIMARY KEY REFERENCES game_session,
    source_version bigint NOT NULL,
    finished_at timestamptz NOT NULL,
    campaign_name text NOT NULL,
    event_id uuid NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    sent_at timestamptz
);
CREATE INDEX pending_finished ON finished_outbox(finished_at) WHERE sent_at IS NULL;
INSERT INTO finished_outbox(session_id,source_version,finished_at,campaign_name)
SELECT s.id,s.version,s.updated_at,c.name FROM game_session s
JOIN campaign c ON c.id=s.campaign_id WHERE s.status='FINISHED';
