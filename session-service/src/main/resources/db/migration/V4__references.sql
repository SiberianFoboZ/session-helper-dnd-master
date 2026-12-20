CREATE TABLE session_reference (
    session_id uuid REFERENCES game_session(id) ON DELETE CASCADE,
    target text NOT NULL,
    data jsonb,
    retry_at timestamptz DEFAULT now(),
    PRIMARY KEY(session_id,target)
);
CREATE INDEX pending_reference ON session_reference(retry_at) WHERE data IS NULL;

-- Also index older plans, pinned cards and all revisions of notes.
CREATE FUNCTION collect_references(game uuid, content jsonb) RETURNS void LANGUAGE sql AS $$
    INSERT INTO session_reference(session_id,target)
    SELECT DISTINCT game, target FROM (
        SELECT m[1] AS target FROM regexp_matches(content::text,
            '\[[^][]+\]\(((?:srd:[a-z0-9._-]{1,180}/(?:ru|en)|card:[a-f0-9-]{36})/[1-9][0-9]{0,8})\)', 'g') m
        UNION ALL
        SELECT 'srd:' || (content#>>'{origin,id}') || '/' || (content#>>'{origin,locale}') || '/' || (content#>>'{origin,revision}')
    ) refs WHERE target IS NOT NULL
    ON CONFLICT DO NOTHING
$$;
SELECT collect_references(id, plan) FROM game_session;
SELECT collect_references(session_id, data) FROM session_card;
SELECT collect_references(session_id, payload) FROM journal_entry WHERE type IN ('NOTE_ADDED','NOTE_EDITED');
