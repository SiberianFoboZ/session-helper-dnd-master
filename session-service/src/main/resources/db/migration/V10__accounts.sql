CREATE TABLE account (
    id uuid PRIMARY KEY,
    email varchar(254) NOT NULL UNIQUE,
    login varchar(48) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE mail_limit (
    email varchar(254) PRIMARY KEY,
    sent_at timestamptz NOT NULL
);

ALTER TABLE campaign ADD COLUMN owner_id uuid REFERENCES account;
ALTER TABLE campaign ADD UNIQUE(id,owner_id);
CREATE INDEX campaign_owner ON campaign(owner_id);
ALTER TABLE game_session ADD COLUMN owner_id uuid;
ALTER TABLE game_session ADD FOREIGN KEY(campaign_id,owner_id)
    REFERENCES campaign(id,owner_id) ON UPDATE CASCADE;

CREATE FUNCTION copy_campaign_owner() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.owner_id := (SELECT owner_id FROM campaign WHERE id=NEW.campaign_id);
    IF NEW.owner_id IS NULL THEN
        RAISE EXCEPTION 'Campaign requires an owner';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER set_game_owner BEFORE INSERT ON game_session
    FOR EACH ROW EXECUTE FUNCTION copy_campaign_owner();
DROP INDEX one_active;
CREATE UNIQUE INDEX one_active_per_owner ON game_session(owner_id) WHERE status='ACTIVE';
CREATE INDEX session_owner ON game_session(owner_id);

ALTER TABLE request_result ADD COLUMN owner_id uuid REFERENCES account;
ALTER TABLE request_result DROP CONSTRAINT request_result_pkey;
CREATE UNIQUE INDEX account_request ON request_result(owner_id,key) NULLS NOT DISTINCT;
