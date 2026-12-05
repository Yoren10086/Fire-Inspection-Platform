CREATE TABLE IF NOT EXISTS nf_workflow_sequence (
    kind VARCHAR(12) PRIMARY KEY,
    next_value BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS nf_task (
    id VARCHAR(64) PRIMARY KEY,
    site_id VARCHAR(40) NOT NULL,
    template_name VARCHAR(120) NOT NULL,
    inspector_id VARCHAR(40) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    submitted_at DATETIME(3) NULL,
    version INT NOT NULL DEFAULT 1,
    FOREIGN KEY (site_id) REFERENCES nf_site(id),
    FOREIGN KEY (inspector_id) REFERENCES nf_user(id)
);

CREATE TABLE IF NOT EXISTS nf_task_item (
    id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    position INT NOT NULL,
    point_id VARCHAR(40) NOT NULL,
    point_name VARCHAR(100) NOT NULL,
    label VARCHAR(200) NOT NULL,
    photo_required BOOLEAN NOT NULL,
    result VARCHAR(12) NOT NULL DEFAULT '',
    reason VARCHAR(500) NOT NULL DEFAULT '',
    UNIQUE (task_id, position),
    FOREIGN KEY (task_id) REFERENCES nf_task(id)
);

CREATE TABLE IF NOT EXISTS nf_issue (
    id VARCHAR(64) PRIMARY KEY,
    site_id VARCHAR(40) NOT NULL,
    point_id VARCHAR(40) NOT NULL,
    point_name VARCHAR(100) NOT NULL,
    source_item_id VARCHAR(64) NULL UNIQUE,
    reporter_id VARCHAR(40) NOT NULL,
    request_id VARCHAR(100) NOT NULL,
    title VARCHAR(100) NOT NULL,
    description VARCHAR(1200) NOT NULL,
    priority VARCHAR(12) NOT NULL,
    status VARCHAR(12) NOT NULL,
    version INT NOT NULL DEFAULT 1,
    found_at DATETIME(3) NOT NULL,
    assignee_id VARCHAR(40) NULL,
    repair_due DATETIME(3) NULL,
    reviewer_id VARCHAR(40) NULL,
    onsite_by VARCHAR(40) NULL,
    onsite_text VARCHAR(1200) NULL,
    onsite_event_id VARCHAR(64) NULL,
    last_repairer_id VARCHAR(40) NULL,
    receipt_event_id VARCHAR(64) NULL,
    signed_by VARCHAR(40) NULL,
    UNIQUE (reporter_id, request_id),
    FOREIGN KEY (site_id) REFERENCES nf_site(id),
    FOREIGN KEY (source_item_id) REFERENCES nf_task_item(id),
    FOREIGN KEY (reporter_id) REFERENCES nf_user(id),
    FOREIGN KEY (assignee_id) REFERENCES nf_user(id),
    FOREIGN KEY (reviewer_id) REFERENCES nf_user(id),
    FOREIGN KEY (onsite_by) REFERENCES nf_user(id),
    FOREIGN KEY (last_repairer_id) REFERENCES nf_user(id),
    FOREIGN KEY (signed_by) REFERENCES nf_user(id)
);

CREATE TABLE IF NOT EXISTS nf_issue_event (
    id VARCHAR(64) PRIMARY KEY,
    issue_id VARCHAR(64) NOT NULL,
    sequence_no INT NOT NULL,
    actor_id VARCHAR(40) NOT NULL,
    actor_name VARCHAR(100) NOT NULL,
    action_name VARCHAR(40) NOT NULL,
    event_text VARCHAR(3000) NOT NULL DEFAULT '',
    event_at DATETIME(3) NOT NULL,
    UNIQUE (issue_id, sequence_no),
    FOREIGN KEY (issue_id) REFERENCES nf_issue(id)
);

CREATE TABLE IF NOT EXISTS nf_issue_contact (
    issue_id VARCHAR(64) NOT NULL,
    contact_id VARCHAR(40) NOT NULL,
    rank_number INT NOT NULL,
    label VARCHAR(24) NOT NULL,
    name VARCHAR(100) NOT NULL,
    phone VARCHAR(32) NOT NULL,
    PRIMARY KEY (issue_id, rank_number),
    UNIQUE (issue_id, contact_id),
    FOREIGN KEY (issue_id) REFERENCES nf_issue(id),
    FOREIGN KEY (contact_id) REFERENCES nf_user(id)
);

INSERT INTO nf_workflow_sequence(kind,next_value)
SELECT 'JC',4 WHERE NOT EXISTS (SELECT kind FROM nf_workflow_sequence WHERE kind='JC');
INSERT INTO nf_workflow_sequence(kind,next_value)
SELECT 'GD',4 WHERE NOT EXISTS (SELECT kind FROM nf_workflow_sequence WHERE kind='GD');
