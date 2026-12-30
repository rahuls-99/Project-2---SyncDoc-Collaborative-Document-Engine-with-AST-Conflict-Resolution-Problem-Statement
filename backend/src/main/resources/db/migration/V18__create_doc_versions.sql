CREATE TABLE IF NOT EXISTS doc_versions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    version_id VARCHAR(64) NOT NULL,
    doc_id VARCHAR(64) NOT NULL,
    version_number INT NOT NULL,
    label VARCHAR(120) NOT NULL,
    snapshot_json LONGTEXT NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_versions_version_id (version_id),
    UNIQUE KEY uk_doc_versions_doc_num (doc_id, version_number),
    KEY idx_doc_versions_doc_created (doc_id, created_at DESC)
);