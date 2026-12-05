CREATE TABLE IF NOT EXISTS nf_notice (
    id VARCHAR(64) PRIMARY KEY,
    title VARCHAR(100) NOT NULL,
    body TEXT NOT NULL,
    sample VARCHAR(20),
    action_path VARCHAR(40),
    action_label VARCHAR(30),
    author_id VARCHAR(40) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    published_at DATETIME(3),
    version INT NOT NULL DEFAULT 1,
    FOREIGN KEY (author_id) REFERENCES nf_user(id)
);

CREATE TABLE IF NOT EXISTS nf_notice_image (
    id VARCHAR(64) PRIMARY KEY,
    notice_id VARCHAR(64),
    owner_id VARCHAR(40) NOT NULL,
    name VARCHAR(200) NOT NULL,
    media_type VARCHAR(40) NOT NULL,
    image_data MEDIUMBLOB NOT NULL,
    uploaded_at DATETIME(3) NOT NULL,
    position INT NOT NULL DEFAULT 0,
    FOREIGN KEY (notice_id) REFERENCES nf_notice(id) ON DELETE CASCADE,
    FOREIGN KEY (owner_id) REFERENCES nf_user(id)
);
