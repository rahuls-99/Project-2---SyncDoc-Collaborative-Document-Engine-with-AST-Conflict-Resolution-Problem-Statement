package com.syncdoc.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@Entity
@Table(
        name = "doc_updates",
        uniqueConstraints = @UniqueConstraint(name = "uk_doc_updates_doc_seq", columnNames = {"doc_id", "seq"}),
        indexes = @Index(name = "idx_doc_updates_doc_id", columnList = "doc_id")
)
public class DocUpdate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "doc_id", nullable = false, length = 128)
    private String docId;

    @Column(name = "seq", nullable = false)
    private Long seq;

    @Column(name = "sender_user_id", nullable = false, length = 128)
    private String senderUserId;

    @Column(name = "sender_email", nullable = false, length = 255)
    private String senderEmail;

    @Column(name = "origin_tag", nullable = false, length = 64)
    private String originTag;

    @Column(name = "delta_payload", nullable = false, columnDefinition = "LONGBLOB")
    private byte[] deltaPayload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "author_email", nullable = false, length = 190)
    private String authorEmail;
    @Column(name = "seq_no", nullable = false)
    private Long seqNo;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (originTag == null || originTag.isBlank()) {
            originTag = "ws-client";
        }

        if (authorEmail == null || authorEmail.isBlank()) {
            authorEmail = senderEmail != null ? senderEmail : "";
        }
        if (seqNo == null) {
            seqNo = seq != null ? seq : 0L;
        }
    }

    public Long getId() { return id; }
    public String getDocId() { return docId; }
    public void setDocId(String docId) { this.docId = docId; }
    public Long getSeq() { return seq; }
    public void setSeq(Long seq) { this.seq = seq; }
    public String getSenderUserId() { return senderUserId; }
    public void setSenderUserId(String senderUserId) { this.senderUserId = senderUserId; }
    public String getSenderEmail() { return senderEmail; }
    public void setSenderEmail(String senderEmail) { this.senderEmail = senderEmail; }
    public String getOriginTag() { return originTag; }
    public void setOriginTag(String originTag) { this.originTag = originTag; }
    public byte[] getDeltaPayload() { return deltaPayload; }
    public void setDeltaPayload(byte[] deltaPayload) { this.deltaPayload = deltaPayload; }
    public Instant getCreatedAt() { return createdAt; }
    public String getAuthorEmail() { return authorEmail; }
    public void setAuthorEmail(String authorEmail) { this.authorEmail = authorEmail; }
    public Long getSeqNo() { return seqNo; }
    public void setSeqNo(Long seqNo) { this.seqNo = seqNo; }
}