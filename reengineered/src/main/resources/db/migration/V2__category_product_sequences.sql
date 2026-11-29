CREATE TABLE category_product_sequences (
    category_id VARCHAR(32) PRIMARY KEY,
    next_value BIGINT NOT NULL,
    CONSTRAINT fk_category_product_sequences_category
        FOREIGN KEY (category_id)
        REFERENCES categories(category_id),
    CONSTRAINT chk_category_product_sequences_next_value
        CHECK (next_value > 0)
);
