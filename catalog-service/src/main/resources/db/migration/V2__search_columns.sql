-- Keep searches off the large JSON documents, including after a bundle upgrade.
ALTER TABLE rule_revision
    ADD COLUMN kind text GENERATED ALWAYS AS (data->>'kind') STORED,
    ADD COLUMN title text GENERATED ALWAYS AS (data->>'title') STORED,
    ADD COLUMN section text GENERATED ALWAYS AS (data->>'section') STORED,
    ADD COLUMN normalized text GENERATED ALWAYS AS
        (replace(lower(data->>'title'),'ё','е')) STORED,
    ADD COLUMN alternatives text GENERATED ALWAYS AS
        (replace(lower((data->>'aliases') || ' ' || (data->>'section')),'ё','е')) STORED;
DROP INDEX current_kind;
CREATE INDEX rule_kind_title ON rule_revision(kind,normalized) WHERE current_entry;
