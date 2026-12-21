package com.syncdoc.backend.service;

import com.syncdoc.backend.entity.DocUpdate;
import com.syncdoc.backend.repository.DocUpdateRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DocUpdatePersistenceService {

    private final DocUpdateRepository docUpdateRepository;

    public DocUpdatePersistenceService(DocUpdateRepository docUpdateRepository) {
        this.docUpdateRepository = docUpdateRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DocUpdate appendDelta(String docId, String senderUserId, String senderEmail, String originTag, byte[] delta) {
        long nextSeq = docUpdateRepository.findTopByDocIdOrderBySeqDesc(docId)
                .map(u -> u.getSeq() + 1L)
                .orElse(1L);

        DocUpdate row = new DocUpdate();
        row.setDocId(docId);
        row.setSeq(nextSeq);
        row.setSenderUserId(senderUserId);
        row.setSenderEmail(senderEmail);
        row.setOriginTag(originTag);
        row.setDeltaPayload(delta);
        return docUpdateRepository.save(row);
    }

    @Transactional(readOnly = true)
    public List<DocUpdate> loadDeltasAfter(String docId, long afterSeq) {
        return docUpdateRepository.findByDocIdAndSeqGreaterThanOrderBySeqAsc(docId, afterSeq);
    }
}
