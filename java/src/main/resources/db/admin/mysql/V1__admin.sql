CREATE TABLE admin_user (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(32) NOT NULL UNIQUE,
    display_name VARCHAR(80) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    enabled BOOLEAN NOT NULL,
    protected_account BOOLEAN NOT NULL DEFAULT FALSE,
    session_version BIGINT NOT NULL DEFAULT 0
) ENGINE = InnoDB;

CREATE TABLE admin_role (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(32) NOT NULL UNIQUE,
    name VARCHAR(80) NOT NULL,
    built_in BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE = InnoDB;

CREATE TABLE admin_user_role (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, role_id),
    INDEX idx_admin_user_role_role (role_id),
    CONSTRAINT fk_admin_user_role_user FOREIGN KEY (user_id) REFERENCES admin_user(id) ON DELETE CASCADE,
    CONSTRAINT fk_admin_user_role_role FOREIGN KEY (role_id) REFERENCES admin_role(id)
) ENGINE = InnoDB;

CREATE TABLE admin_menu (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    parent_id BIGINT,
    label VARCHAR(80) NOT NULL,
    page_key VARCHAR(32),
    sort_order INT NOT NULL,
    enabled BOOLEAN NOT NULL,
    system_entry BOOLEAN NOT NULL DEFAULT FALSE,
    INDEX idx_admin_menu_parent (parent_id),
    CONSTRAINT fk_admin_menu_parent FOREIGN KEY (parent_id) REFERENCES admin_menu(id)
) ENGINE = InnoDB;

CREATE TABLE admin_role_menu (
    role_id BIGINT NOT NULL,
    menu_id BIGINT NOT NULL,
    PRIMARY KEY (role_id, menu_id),
    INDEX idx_admin_role_menu_menu (menu_id),
    CONSTRAINT fk_admin_role_menu_role FOREIGN KEY (role_id) REFERENCES admin_role(id) ON DELETE CASCADE,
    CONSTRAINT fk_admin_role_menu_menu FOREIGN KEY (menu_id) REFERENCES admin_menu(id) ON DELETE CASCADE
) ENGINE = InnoDB;

INSERT INTO admin_role (code, name, built_in) VALUES ('ADMIN', 'Administrator', TRUE), ('USER', 'Standard user', TRUE);

INSERT INTO admin_menu (label, page_key, sort_order, enabled, system_entry) VALUES
    ('Dashboard', 'dashboard', 10, TRUE, FALSE),
    ('My account', 'account', 20, TRUE, FALSE),
    ('Administration', NULL, 30, TRUE, TRUE);

INSERT INTO admin_menu (parent_id, label, page_key, sort_order, enabled, system_entry)
    SELECT id, 'Users', 'users', 10, TRUE, TRUE FROM admin_menu WHERE system_entry AND page_key IS NULL;
INSERT INTO admin_menu (parent_id, label, page_key, sort_order, enabled, system_entry)
    SELECT id, 'Roles', 'roles', 20, TRUE, TRUE FROM admin_menu WHERE system_entry AND page_key IS NULL;
INSERT INTO admin_menu (parent_id, label, page_key, sort_order, enabled, system_entry)
    SELECT id, 'Menus', 'menus', 30, TRUE, TRUE FROM admin_menu WHERE system_entry AND page_key IS NULL;

INSERT INTO admin_role_menu (role_id, menu_id)
    SELECT admin_role.id, admin_menu.id FROM admin_role CROSS JOIN admin_menu
    WHERE admin_role.code = 'USER' AND admin_menu.page_key IN ('dashboard', 'account');
