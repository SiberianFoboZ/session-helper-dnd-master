ALTER TABLE campaign
    ADD COLUMN heroes jsonb NOT NULL DEFAULT '[]',
    ADD COLUMN battle jsonb,
    ADD COLUMN party_version bigint NOT NULL DEFAULT 0;
