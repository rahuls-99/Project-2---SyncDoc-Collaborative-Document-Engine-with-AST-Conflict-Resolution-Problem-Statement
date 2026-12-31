package com.syncdoc.backend.repository;

import com.syncdoc.backend.entity.DocumentBlock;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocumentBlockRepository extends JpaRepository<DocumentBlock, String> {

    @Query("""
        SELECT b
        FROM DocumentBlock b
        WHERE b.documentId = :documentId
        ORDER BY b.orderIndex ASC
        """)
    List<DocumentBlock> findAllByDocumentIdOrdered(@Param("documentId") String documentId);
}
