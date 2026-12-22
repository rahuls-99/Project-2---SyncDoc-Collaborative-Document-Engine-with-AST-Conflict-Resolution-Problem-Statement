package com.syncdoc.backend.repository;

import com.syncdoc.backend.entity.DocUpdate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DocUpdateRepository extends JpaRepository<DocUpdate, Long> {

    Optional<DocUpdate> findTopByDocIdOrderBySeqDesc(String docId);

    List<DocUpdate> findByDocIdAndSeqGreaterThanOrderBySeqAsc(String docId, Long afterSeq);
    List<DocUpdate> findByDocIdAndSeqGreaterThanOrderBySeqAsc(String docId, long seq);

    long countByDocId(String docId);

    @Query("SELECT MAX(d.seq) FROM DocUpdate d WHERE d.docId = :docId")
    Long findMaxSeqByDocId(@Param("docId") String docId);

    @Query("SELECT MAX(d.seqNo) FROM DocUpdate d WHERE d.docId = :docId")
    Long findMaxSeqNoByDocId(@Param("docId") String docId);

}
