package com.syncdoc.backend.repository;

import com.syncdoc.backend.entity.DocVersion;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocVersionRepository extends JpaRepository<DocVersion, Long> {

    Page<DocVersion> findByDocIdOrderByVersionNumberDesc(String docId, Pageable pageable);

    Optional<DocVersion> findByDocIdAndVersionId(String docId, String versionId);

    @Query("SELECT COALESCE(MAX(v.versionNumber), 0) FROM DocVersion v WHERE v.docId = :docId")
    int findMaxVersionNumber(@Param("docId") String docId);
}
