package com.syncdoc.backend.entity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
@Entity
@Table(name = "validation_failure_logs")
public class ValidationFailureLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "document_id", length = 128)
    private String documentId;
    @Column(name = "block_id", length = 128)
    private String blockId;
    @Column(name = "error_code", nullable = false, length = 64)
    private String errorCode;
    @Column(name = "http_status", nullable = false)
    private int httpStatus;
    @Column(name = "request_path", nullable = false, length = 255)
    private String requestPath;
    @Column(name = "sanitized_message", nullable = false, length = 512)
    private String sanitizedMessage;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    public Long getId() {
        return id;
    }
    public void setDocumentId(String documentId) {
        this.documentId = documentId;
    }
    public void setBlockId(String blockId) {
        this.blockId = blockId;
    }
    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }
    public void setHttpStatus(int httpStatus) {
        this.httpStatus = httpStatus;
    }
    public void setRequestPath(String requestPath) {
        this.requestPath = requestPath;
    }
    public void setSanitizedMessage(String sanitizedMessage) {
        this.sanitizedMessage = sanitizedMessage;
    }
}
