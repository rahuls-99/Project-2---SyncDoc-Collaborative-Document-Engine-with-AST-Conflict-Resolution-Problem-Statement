CREATE TABLE IF NOT EXISTS validation_failure_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    document_id VARCHAR(128) NULL,
    block_id VARCHAR(128) NULL,
    error_code VARCHAR(64) NOT NULL,
    http_status INT NOT NULL,
    request_path VARCHAR(255) NOT NULL,
    sanitized_message VARCHAR(512) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_val_fail_doc_time (document_id, created_at)
);
