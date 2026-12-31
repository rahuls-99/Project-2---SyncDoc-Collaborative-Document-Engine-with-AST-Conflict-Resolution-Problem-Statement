package com.syncdoc.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(
        name = "document_blocks",
        indexes = {
                @Index(name = "idx_doc_blocks_doc_order", columnList = "document_id, order_index"),
                @Index(name = "idx_doc_blocks_doc_parent", columnList = "document_id, parent_block_id")
        }
)
public class DocumentBlock {

    @Id
    @Column(length = 64, nullable = false)
    private String id;

    @Column(name = "document_id", length = 64, nullable = false)
    private String documentId;

    @Column(name = "parent_block_id", length = 64)
    private String parentBlockId;

    @Column(name = "order_index", nullable = false)
    private int orderIndex;

    @Column(name = "block_type", length = 32, nullable = false)
    private String blockType;

    @Column(name = "content_json", columnDefinition = "LONGTEXT", nullable = false)
    private String contentJson;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getDocumentId() {
        return documentId;
    }

    public void setDocumentId(String documentId) {
        this.documentId = documentId;
    }

    public String getParentBlockId() {
        return parentBlockId;
    }

    public void setParentBlockId(String parentBlockId) {
        this.parentBlockId = parentBlockId;
    }

    public int getOrderIndex() {
        return orderIndex;
    }

    public void setOrderIndex(int orderIndex) {
        this.orderIndex = orderIndex;
    }

    public String getBlockType() {
        return blockType;
    }

    public void setBlockType(String blockType) {
        this.blockType = blockType;
    }

    public String getContentJson() {
        return contentJson;
    }

    public void setContentJson(String contentJson) {
        this.contentJson = contentJson;
    }
}
