CREATE TABLE campaign_image (
    campaign_id uuid NOT NULL REFERENCES campaign,
    id uuid NOT NULL,
    mime text NOT NULL CHECK(mime IN ('image/png','image/jpeg')),
    content bytea NOT NULL CHECK(octet_length(content) BETWEEN 1 AND 4194304),
    PRIMARY KEY(campaign_id,id)
);
