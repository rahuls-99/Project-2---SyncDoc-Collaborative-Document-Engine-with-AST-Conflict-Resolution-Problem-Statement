package com.syncdoc.backend.repository;

import com.syncdoc.backend.model.Document;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DocumentRepository extends JpaRepository<Document, Long> {

    List<Document> findByOwnerUserIdOrderByUpdatedAtDesc(String ownerUserId);

    Optional<Document> findByDocId(String docId);
}
