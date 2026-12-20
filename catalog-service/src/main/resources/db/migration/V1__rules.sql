CREATE TABLE catalog_state (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    namespace uuid NOT NULL DEFAULT gen_random_uuid(),
    digest text NOT NULL DEFAULT ''
);
INSERT INTO catalog_state DEFAULT VALUES;

CREATE TABLE rule_revision (
    id text NOT NULL,
    locale text NOT NULL CHECK(locale IN ('ru','en')),
    revision integer NOT NULL CHECK(revision > 0),
    current_entry boolean NOT NULL DEFAULT true,
    data jsonb NOT NULL,
    PRIMARY KEY(id, locale, revision)
);
CREATE UNIQUE INDEX current_rule ON rule_revision(id,locale) WHERE current_entry;
CREATE INDEX current_kind ON rule_revision ((data->>'kind')) WHERE current_entry;

CREATE TABLE catalog_outbox (
    event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    digest text NOT NULL,
    created_at timestamptz DEFAULT now(),
    sent_at timestamptz
);
