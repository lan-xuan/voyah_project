CREATE TABLE shop_store (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    enabled BOOLEAN NOT NULL
);

CREATE TABLE shop_store_user (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL REFERENCES shop_store(id),
    user_id BIGINT NOT NULL REFERENCES admin_user(id),
    role VARCHAR(16) NOT NULL,
    enabled BOOLEAN NOT NULL,
    UNIQUE (store_id, user_id)
);

CREATE TABLE shop_item (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL REFERENCES shop_store(id),
    code VARCHAR(32) NOT NULL,
    name VARCHAR(100) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    unit VARCHAR(16) NOT NULL,
    price_cents BIGINT NOT NULL,
    enabled BOOLEAN NOT NULL,
    UNIQUE (store_id, code),
    UNIQUE (store_id, id)
);

CREATE TABLE shop_project (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL REFERENCES shop_store(id),
    code VARCHAR(32) NOT NULL,
    name VARCHAR(100) NOT NULL,
    price_cents BIGINT NOT NULL,
    member_price_cents BIGINT,
    commission_bps INT NOT NULL,
    enabled BOOLEAN NOT NULL,
    UNIQUE (store_id, code),
    UNIQUE (store_id, id)
);

CREATE TABLE shop_customer (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL REFERENCES shop_store(id),
    code VARCHAR(32) NOT NULL,
    name VARCHAR(100) NOT NULL,
    phone VARCHAR(32),
    enabled BOOLEAN NOT NULL,
    wallet_cents BIGINT NOT NULL DEFAULT 0 CHECK (wallet_cents >= 0),
    points BIGINT NOT NULL DEFAULT 0 CHECK (points >= 0),
    UNIQUE (store_id, code),
    UNIQUE (store_id, id)
);

CREATE TABLE shop_inventory (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    quantity DECIMAL(18,3) NOT NULL CHECK (quantity >= 0),
    UNIQUE (store_id, item_id),
    FOREIGN KEY (store_id, item_id) REFERENCES shop_item(store_id, id)
);

CREATE TABLE shop_movement (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL REFERENCES admin_user(id),
    action VARCHAR(20) NOT NULL,
    prior_quantity DECIMAL(18,3) NOT NULL,
    delta DECIMAL(18,3) NOT NULL,
    after_quantity DECIMAL(18,3) NOT NULL,
    source VARCHAR(16) NOT NULL,
    source_ref VARCHAR(100),
    request_key VARCHAR(64),
    reason VARCHAR(250) NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    FOREIGN KEY (store_id, item_id) REFERENCES shop_item(store_id, id)
);
CREATE INDEX idx_shop_movement_date ON shop_movement (store_id, recorded_at, id);
CREATE UNIQUE INDEX uq_shop_movement_request ON shop_movement (store_id, request_key);

CREATE TABLE shop_import (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL REFERENCES shop_store(id),
    actor_id BIGINT NOT NULL REFERENCES admin_user(id),
    template VARCHAR(20) NOT NULL,
    state VARCHAR(20) NOT NULL,
    fingerprint CHAR(64) NOT NULL,
    payload LONGTEXT NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    UNIQUE (store_id, template, fingerprint)
);

CREATE TABLE shop_sale (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL REFERENCES shop_store(id),
    code VARCHAR(64) NOT NULL,
    customer_id BIGINT,
    plate VARCHAR(20),
    status VARCHAR(16) NOT NULL,
    source VARCHAR(16) NOT NULL,
    source_ref VARCHAR(64),
    import_batch_id BIGINT REFERENCES shop_import(id),
    actor_id BIGINT NOT NULL REFERENCES admin_user(id),
    occurred_at DATETIME(6) NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    reversed_at DATETIME(6),
    payment VARCHAR(20) NOT NULL,
    note VARCHAR(250),
    reversal_reason VARCHAR(250),
    reversal_actor_id BIGINT REFERENCES admin_user(id),
    discount_cents BIGINT NOT NULL CHECK (discount_cents >= 0),
    total_cents BIGINT NOT NULL CHECK (total_cents >= 0),
    commission_cents BIGINT NOT NULL CHECK (commission_cents >= 0),
    UNIQUE (store_id, code),
    UNIQUE (store_id, source, source_ref),
    UNIQUE (store_id, id),
    FOREIGN KEY (store_id, customer_id) REFERENCES shop_customer(store_id, id)
);
CREATE INDEX idx_shop_sale_date ON shop_sale (store_id, occurred_at, id);
CREATE INDEX idx_shop_sale_actor ON shop_sale (store_id, actor_id, occurred_at);
CREATE INDEX idx_shop_sale_reverse ON shop_sale (store_id, reversed_at);

CREATE TABLE shop_customer_package (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    purchased_uses INT NOT NULL CHECK (purchased_uses > 0),
    remaining_uses INT NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    UNIQUE (store_id, id),
    CONSTRAINT chk_shop_package_uses CHECK (remaining_uses >= 0 AND remaining_uses <= purchased_uses),
    FOREIGN KEY (store_id, customer_id) REFERENCES shop_customer(store_id, id),
    FOREIGN KEY (store_id, project_id) REFERENCES shop_project(store_id, id)
);

CREATE TABLE shop_sale_line (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    sale_id BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    reference_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    unit VARCHAR(16) NOT NULL,
    quantity DECIMAL(18,3) NOT NULL CHECK (quantity > 0),
    price_cents BIGINT NOT NULL CHECK (price_cents >= 0),
    amount_cents BIGINT NOT NULL CHECK (amount_cents >= 0),
    commission_cents BIGINT NOT NULL CHECK (commission_cents >= 0),
    package_id BIGINT,
    FOREIGN KEY (store_id, sale_id) REFERENCES shop_sale(store_id, id),
    FOREIGN KEY (store_id, package_id) REFERENCES shop_customer_package(store_id, id)
);
CREATE INDEX idx_shop_line_sale ON shop_sale_line (store_id, sale_id);

CREATE TABLE shop_benefit_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL REFERENCES admin_user(id),
    kind VARCHAR(20) NOT NULL,
    delta BIGINT NOT NULL,
    sale_id BIGINT REFERENCES shop_sale(id),
    reason VARCHAR(250) NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    FOREIGN KEY (store_id, customer_id) REFERENCES shop_customer(store_id, id)
);
CREATE INDEX idx_shop_benefit_customer ON shop_benefit_log (store_id, customer_id, id);

CREATE TABLE shop_audit (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    store_id BIGINT NOT NULL REFERENCES shop_store(id),
    actor_id BIGINT NOT NULL REFERENCES admin_user(id),
    action VARCHAR(32) NOT NULL,
    target VARCHAR(100) NOT NULL,
    reason VARCHAR(250),
    recorded_at DATETIME(6) NOT NULL
);
CREATE INDEX idx_shop_audit_date ON shop_audit (store_id, id);

ALTER TABLE shop_store_user ADD FOREIGN KEY (store_id) REFERENCES shop_store(id), ADD FOREIGN KEY (user_id) REFERENCES admin_user(id);
ALTER TABLE shop_item ADD FOREIGN KEY (store_id) REFERENCES shop_store(id);
ALTER TABLE shop_project ADD FOREIGN KEY (store_id) REFERENCES shop_store(id);
ALTER TABLE shop_customer ADD FOREIGN KEY (store_id) REFERENCES shop_store(id);
ALTER TABLE shop_movement ADD FOREIGN KEY (actor_id) REFERENCES admin_user(id);
ALTER TABLE shop_import ADD FOREIGN KEY (store_id) REFERENCES shop_store(id), ADD FOREIGN KEY (actor_id) REFERENCES admin_user(id);
ALTER TABLE shop_sale ADD FOREIGN KEY (store_id) REFERENCES shop_store(id), ADD FOREIGN KEY (import_batch_id) REFERENCES shop_import(id),
    ADD FOREIGN KEY (actor_id) REFERENCES admin_user(id), ADD FOREIGN KEY (reversal_actor_id) REFERENCES admin_user(id);
ALTER TABLE shop_benefit_log ADD FOREIGN KEY (actor_id) REFERENCES admin_user(id), ADD FOREIGN KEY (sale_id) REFERENCES shop_sale(id);
ALTER TABLE shop_audit ADD FOREIGN KEY (store_id) REFERENCES shop_store(id), ADD FOREIGN KEY (actor_id) REFERENCES admin_user(id);
