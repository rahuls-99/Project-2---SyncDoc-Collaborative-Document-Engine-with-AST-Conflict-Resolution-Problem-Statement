package com.syncdoc.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "doc_updates")
public class DocUpdate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "doc_id", nullable = false)
    private Long docId;

    @Column(name = "seq_no", nullable = false)
    private Long seqNo;

    @Column(name = "author_email", nullable = false, length = 190)
    private String authorEmail;

    @Lob
    @Column(name = "delta_payload", nullable = false, columnDefinition = "LONGBLOB")
    private byte[] deltaPayload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public Long getDocId() { return docId; }
    public void setDocId(Long docId) { this.docId = docId; }
    public Long getSeqNo() { return seqNo; }
    public void setSeqNo(Long seqNo) { this.seqNo = seqNo; }
    public String getAuthorEmail() { return authorEmail; }
    public void setAuthorEmail(String authorEmail) { this.authorEmail = authorEmail; }
    public byte[] getDeltaPayload() { return deltaPayload; }
    public void setDeltaPayload(byte[] deltaPayload) { this.deltaPayload = deltaPayload; }
    public Instant getCreatedAt() { return createdAt; }
}
