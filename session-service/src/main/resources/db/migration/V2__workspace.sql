CREATE TABLE session_card (
    session_id uuid NOT NULL REFERENCES game_session(id) ON DELETE CASCADE,
    card_id uuid NOT NULL,
    data jsonb NOT NULL,
    PRIMARY KEY (session_id,card_id)
);

CREATE INDEX note_versions ON journal_entry(session_id,(payload->>'noteId'),seq DESC)
    WHERE type IN ('NOTE_ADDED','NOTE_EDITED');
