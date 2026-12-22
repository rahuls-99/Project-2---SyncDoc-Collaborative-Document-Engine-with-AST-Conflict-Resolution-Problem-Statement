package com.syncdoc.backend.service;

import com.syncdoc.backend.entity.DocUpdate;
import com.syncdoc.backend.repository.DocUpdateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class DocUpdatePersistenceService {

    public record PendingDelta(
            byte[] deltaPayload,
            String senderUserId,
            String senderEmail,
            String authorEmail,
            String originTag,
            Instant receivedAt
    ) {
        public PendingDelta {
            deltaPayload = deltaPayload == null ? new byte[0] : deltaPayload.clone();
            receivedAt = receivedAt != null ? receivedAt : Instant.now();
        }

        public int byteLength() {
            return deltaPayload.length;
        }
    }

    private final DocUpdateRepository docUpdateRepository;

    public DocUpdatePersistenceService(DocUpdateRepository docUpdateRepository) {
        this.docUpdateRepository = docUpdateRepository;
    }

    @Transactional(readOnly = true)
    public List<DocUpdate> loadDeltasAfter(String docId, long afterSeq) {
        return docUpdateRepository.findByDocIdAndSeqGreaterThanOrderBySeqAsc(docId, afterSeq);
    }

    @Transactional
    public DocUpdate persistUpdate(
            String docId,
            byte[] deltaPayload,
            String senderUserId,
            String senderEmail,
            String authorEmail,
            String originTag
    ) {
        List<DocUpdate> saved = persistBatch(
                docId,
                List.of(new PendingDelta(
                        deltaPayload,
                        senderUserId,
                        senderEmail,
                        authorEmail,
                        originTag,
                        Instant.now()
                ))
        );
        return saved.get(0);
    }

    @Transactional
    public List<DocUpdate> persistBatch(String docId, List<PendingDelta> batch) {
        if (batch == null || batch.isEmpty()) {
            return List.of();
        }

        long nextSeq = resolveNextSequence(docId);
        List<DocUpdate> entities = new ArrayList<>(batch.size());

        for (PendingDelta item : batch) {
            String resolvedEmail = item.senderEmail() != null ? item.senderEmail() : "";
            String resolvedUserId = (item.senderUserId() != null && !item.senderUserId().isBlank())
                    ? item.senderUserId()
                    : resolvedEmail;
            String resolvedAuthor = (item.authorEmail() != null && !item.authorEmail().isBlank())
                    ? item.authorEmail()
                    : resolvedEmail;

            DocUpdate entity = new DocUpdate();
            entity.setDocId(docId);
            entity.setSeq(nextSeq);
            entity.setSeqNo(nextSeq);
            entity.setDeltaPayload(item.deltaPayload());
            entity.setSenderUserId(resolvedUserId);
            entity.setSenderEmail(resolvedEmail);
            entity.setAuthorEmail(resolvedAuthor);
            entity.setOriginTag(item.originTag() != null ? item.originTag() : "ws-client");
            entities.add(entity);
            nextSeq++;
        }

        return docUpdateRepository.saveAll(entities);
    }

    private long resolveNextSequence(String docId) {
        Long maxSeq = docUpdateRepository.findMaxSeqByDocId(docId);
        Long maxSeqNo = docUpdateRepository.findMaxSeqNoByDocId(docId);
        long currentMax = Math.max(
                maxSeq == null ? 0L : maxSeq,
                maxSeqNo == null ? 0L : maxSeqNo
        );
        return currentMax + 1L;
    }
}
