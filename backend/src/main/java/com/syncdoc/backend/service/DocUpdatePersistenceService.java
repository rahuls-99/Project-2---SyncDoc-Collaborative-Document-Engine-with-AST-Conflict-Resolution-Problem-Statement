package com.syncdoc.backend.service;

import com.syncdoc.backend.entity.DocUpdate;
import com.syncdoc.backend.repository.DocUpdateRepository;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Service;

@Service
public class DocUpdatePersistenceService {

    private record PendingDelta(String authorEmail, byte[] payload) {}

    private final DocUpdateRepository docUpdateRepository;
    private final ConcurrentHashMap<Long, ConcurrentLinkedQueue<PendingDelta>> buffers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, AtomicLong> sequences = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

    public DocUpdatePersistenceService(DocUpdateRepository docUpdateRepository) {
        this.docUpdateRepository = docUpdateRepository;
        this.scheduler.scheduleAtFixedRate(this::flushAll, 2, 2, TimeUnit.SECONDS);
    }

    public void enqueueDelta(Long docId, String authorEmail, byte[] payload) {
        ConcurrentLinkedQueue<PendingDelta> queue =
                buffers.computeIfAbsent(docId, k -> new ConcurrentLinkedQueue<>());
        queue.add(new PendingDelta(authorEmail, payload));
        if (queue.size() >= 32) {
            flushDoc(docId);
        }
    }

    public void flushAll() {
        for (Long docId : buffers.keySet()) {
            flushDoc(docId);
        }
    }

    public void flushDoc(Long docId) {
        ConcurrentLinkedQueue<PendingDelta> queue = buffers.get(docId);
        if (queue == null || queue.isEmpty()) {
            return;
        }
        AtomicLong seq = sequences.computeIfAbsent(docId, id -> {
            long last = docUpdateRepository.findTopByDocIdOrderBySeqNoDesc(id)
                    .map(DocUpdate::getSeqNo)
                    .orElse(0L);
            return new AtomicLong(last);
        });

        List<DocUpdate> batch = new ArrayList<>();
        PendingDelta item;
        while ((item = queue.poll()) != null) {
            DocUpdate entity = new DocUpdate();
            entity.setDocId(docId);
            entity.setSeqNo(seq.incrementAndGet());
            entity.setAuthorEmail(item.authorEmail());
            entity.setDeltaPayload(item.payload());
            batch.add(entity);
        }
        if (!batch.isEmpty()) {
            docUpdateRepository.saveAll(batch);
        }
    }

    @PreDestroy
    public void shutdown() {
        flushAll();
        scheduler.shutdownNow();
    }
}
