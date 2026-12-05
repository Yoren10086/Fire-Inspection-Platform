CREATE TABLE IF NOT EXISTS nf_user (
    id VARCHAR(40) PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    role VARCHAR(30) NOT NULL,
    phone VARCHAR(30) NOT NULL,
    password_hash VARCHAR(160) NOT NULL,
    demo_access BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS nf_login_identity (
    user_id VARCHAR(40) PRIMARY KEY,
    username VARCHAR(40) NOT NULL UNIQUE,
    email VARCHAR(254) UNIQUE,
    FOREIGN KEY (user_id) REFERENCES nf_user(id)
);

CREATE TABLE IF NOT EXISTS nf_site (
    id VARCHAR(40) PRIMARY KEY,
    name VARCHAR(100) NOT NULL UNIQUE,
    manager_id VARCHAR(40) NOT NULL,
    reviewer_id VARCHAR(40) NOT NULL,
    primary_id VARCHAR(40) NOT NULL,
    backup_id VARCHAR(40) NOT NULL,
    FOREIGN KEY (manager_id) REFERENCES nf_user(id),
    FOREIGN KEY (reviewer_id) REFERENCES nf_user(id),
    FOREIGN KEY (primary_id) REFERENCES nf_user(id),
    FOREIGN KEY (backup_id) REFERENCES nf_user(id)
);

CREATE TABLE IF NOT EXISTS nf_user_site (
    user_id VARCHAR(40) NOT NULL,
    site_id VARCHAR(40) NOT NULL,
    PRIMARY KEY (user_id, site_id),
    FOREIGN KEY (user_id) REFERENCES nf_user(id)
);

CREATE TABLE IF NOT EXISTS nf_point (
    id VARCHAR(40) PRIMARY KEY,
    site_id VARCHAR(40) NOT NULL,
    name VARCHAR(100) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    position INT NOT NULL DEFAULT 1,
    FOREIGN KEY (site_id) REFERENCES nf_site(id)
);

CREATE TABLE IF NOT EXISTS nf_template (
    id VARCHAR(40) PRIMARY KEY,
    site_id VARCHAR(40) NOT NULL,
    name VARCHAR(100) NOT NULL,
    FOREIGN KEY (site_id) REFERENCES nf_site(id)
);

CREATE TABLE IF NOT EXISTS nf_template_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id VARCHAR(40) NOT NULL,
    point_id VARCHAR(40) NOT NULL,
    label VARCHAR(200) NOT NULL,
    photo_required BOOLEAN NOT NULL DEFAULT FALSE,
    position INT NOT NULL,
    UNIQUE (template_id, position),
    FOREIGN KEY (template_id) REFERENCES nf_template(id),
    FOREIGN KEY (point_id) REFERENCES nf_point(id)
);

CREATE TABLE IF NOT EXISTS nf_session (
    token_hash VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(40) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    FOREIGN KEY (user_id) REFERENCES nf_user(id)
);

CREATE TABLE IF NOT EXISTS nf_config_counter (
    key_name VARCHAR(10) PRIMARY KEY,
    next_value BIGINT NOT NULL
);

INSERT IGNORE INTO nf_config_counter (key_name, next_value) VALUES ('global', 10);

CREATE TABLE IF NOT EXISTS nf_attachment (
    id VARCHAR(64) PRIMARY KEY,
    owner_id VARCHAR(40) NOT NULL,
    name VARCHAR(255) NOT NULL,
    media_type VARCHAR(40) NOT NULL,
    byte_length BIGINT NOT NULL,
    stored_name VARCHAR(100) NOT NULL UNIQUE,
    created_at TIMESTAMP NOT NULL,
    task_item_id VARCHAR(64),
    issue_event_id VARCHAR(64),
    FOREIGN KEY (owner_id) REFERENCES nf_user(id)
);
