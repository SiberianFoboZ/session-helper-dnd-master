ALTER TABLE rule_revision ADD COLUMN body_search tsvector GENERATED ALWAYS AS
    (to_tsvector('russian'::regconfig,replace(lower(data->>'body'),'ё','е'))) STORED;
CREATE INDEX current_body ON rule_revision USING gin(body_search) WHERE current_entry;
