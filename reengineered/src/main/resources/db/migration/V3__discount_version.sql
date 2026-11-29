ALTER TABLE discounts
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE discounts
    ADD CONSTRAINT chk_discounts_version CHECK (version >= 0);
