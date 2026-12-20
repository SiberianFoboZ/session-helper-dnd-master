CREATE FUNCTION history_terms(content text) RETURNS text[]
LANGUAGE SQL IMMUTABLE STRICT PARALLEL SAFE AS $$
    SELECT tsvector_to_array(to_tsvector('russian'::regconfig,replace(lower(content),'ё','е')))
$$;

CREATE TABLE session_index (
    session_id uuid PRIMARY KEY,
    source_version bigint NOT NULL,
    campaign_id uuid NOT NULL,
    campaign_name text NOT NULL,
    title text NOT NULL,
    started_at timestamptz NOT NULL,
    finished_at timestamptz NOT NULL,
    summary text NOT NULL,
    done_count integer NOT NULL,
    skipped_count integer NOT NULL,
    page_count integer NOT NULL,
    note_count integer NOT NULL,
    terms text[] NOT NULL
);
CREATE INDEX timeline ON session_index(finished_at DESC,session_id DESC);
CREATE INDEX campaign_timeline ON session_index(campaign_id,finished_at DESC,session_id DESC);
CREATE INDEX search_terms ON session_index USING gin(terms);

CREATE TABLE inbox (
    event_id uuid PRIMARY KEY,
    session_id uuid NOT NULL,
    source_version bigint NOT NULL,
    processed_at timestamptz NOT NULL DEFAULT now()
);
