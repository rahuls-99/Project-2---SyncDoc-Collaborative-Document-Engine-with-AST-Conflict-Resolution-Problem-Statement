package com.syncdoc.backend.repository;

import com.syncdoc.backend.entity.DocUpdate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DocUpdateRepository extends JpaRepository<DocUpdate, Long> {

    Optional<DocUpdate> findTopByDocIdOrderBySeqNoDesc(Long docId);

    List<DocUpdate> findByDocIdAndSeqNoGreaterThanOrderBySeqNoAsc(Long docId, Long seqNo);
}
