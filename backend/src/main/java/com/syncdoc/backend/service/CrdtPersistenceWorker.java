package com.syncdoc.backend.service;

import com.syncdoc.backend.config.CrdtPersistenceProperties;
import com.syncdoc.backend.service.DocUpdatePersistenceService.PendingDelta;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

@Component
@EnableConfigurationProperties(CrdtPersistenceProperties.class)
public class CrdtPersistenceWorker {

    private static final Logger log = LoggerFactory.getLogger(CrdtPersistenceWorker.class);

    private static final class DocBuffer {
        final String docId;
        final ReentrantLock flushLock = new ReentrantLock();
        final List<PendingDelta> pending = new ArrayList<>();
        int pendingBytes = 0;
        ScheduledFuture<?> scheduledFlush;
        volatile boolean dirty = false;

        DocBuffer(String docId) {
            this.docId = docId;
        }
    }

    private final DocUpdatePersistenceService persistenceService;
    private final CrdtPersistenceProperties props;
    private final ConcurrentHashMap<String, DocBuffer> buffers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    private final AtomicBoolean shutdownFlushed = new AtomicBoolean(false);

    public CrdtPersistenceWorker(
            DocUpdatePersistenceService persistenceService,
            CrdtPersistenceProperties props
    ) {
        this.persistenceService = persistenceService;
        this.props = props;
        this.scheduler = Executors.newScheduledThreadPool(
                Math.max(1, props.getWorkerThreads()),
                runnable -> {
                    Thread t = new Thread(runnable, "crdt-persistence-worker");
                    t.setDaemon(false);
                    return t;
                }
        );
    }

    public void enqueue(
            String docId,
            byte[] deltaPayload,
            String senderEmail,
            String authorEmail,
            String originTag
    ) {
        enqueue(docId, deltaPayload, senderEmail, senderEmail, authorEmail, originTag);
    }
    public void enqueue(
            String docId,
            byte[] deltaPayload,
            String senderUserId,
            String senderEmail,
            String authorEmail,
            String originTag
    ) {
        if (deltaPayload == null || deltaPayload.length == 0) {
            return;
        }

        PendingDelta delta = new PendingDelta(
                deltaPayload.clone(),
                senderUserId,
                senderEmail,
                authorEmail,
                originTag,
                Instant.now()
        );

        if (shuttingDown.get()) {
            flushImmediate(docId, List.of(delta));
            return;
        }

        DocBuffer buffer = buffers.computeIfAbsent(docId, DocBuffer::new);
        boolean triggerEarlyFlush = false;

        buffer.flushLock.lock();
        try {
            buffer.pending.add(delta);
            buffer.pendingBytes += delta.byteLength();
            buffer.dirty = true;

            if (buffer.scheduledFlush != null) {
                buffer.scheduledFlush.cancel(false);
                buffer.scheduledFlush = null;
            }

            if (buffer.pending.size() >= props.getMaxBatchUpdates()
                    || buffer.pendingBytes >= props.getMaxBatchBytes()) {
                triggerEarlyFlush = true;
            } else {
                buffer.scheduledFlush = scheduler.schedule(
                        () -> flushDoc(docId),
                        props.getMaxDebounceMs(),
                        TimeUnit.MILLISECONDS
                );
            }
        } finally {
            buffer.flushLock.unlock();
        }

        if (triggerEarlyFlush) {
            scheduler.execute(() -> flushDoc(docId));
        }
    }

    public void flushOnLastDisconnect(String docId) {
        flushDoc(docId);
    }

    public void flushDoc(String docId) {
        DocBuffer buffer = buffers.get(docId);
        if (buffer == null) {
            return;
        }

        buffer.flushLock.lock();
        List<PendingDelta> batchToWrite;
        try {
            if (buffer.scheduledFlush != null) {
                buffer.scheduledFlush.cancel(false);
                buffer.scheduledFlush = null;
            }
            if (buffer.pending.isEmpty()) {
                buffer.dirty = false;
                return;
            }
            batchToWrite = new ArrayList<>(buffer.pending);
            buffer.pending.clear();
            buffer.pendingBytes = 0;
            buffer.dirty = false;
        } finally {
            buffer.flushLock.unlock();
        }

        flushImmediate(docId, batchToWrite);
    }

    public void flushAllSync() {
        List<String> docIds = new ArrayList<>(buffers.keySet());
        if (docIds.isEmpty()) {
            return;
        }

        List<Future<?>> futures = new ArrayList<>(docIds.size());
        for (String docId : docIds) {
            futures.add(scheduler.submit(() -> flushDoc(docId)));
        }

        long deadline = System.currentTimeMillis() + props.getShutdownFlushTimeoutMs();
        for (int i = 0; i < futures.size(); i++) {
            long remainingMs = Math.max(1L, deadline - System.currentTimeMillis());
            try {
                futures.get(i).get(remainingMs, TimeUnit.MILLISECONDS);
            } catch (Exception ex) {
                log.warn("Fallback synchronous flush for docId={} after timeout/error: {}", docIds.get(i), ex.getMessage());
                flushDoc(docIds.get(i));
            }
        }
    }

    private void flushImmediate(String docId, List<PendingDelta> batch) {
        if (batch == null || batch.isEmpty()) {
            return;
        }
        try {
            persistenceService.persistBatch(docId, batch);
            log.debug("Flushed {} CRDT deltas for docId={}", batch.size(), docId);
        } catch (Exception ex) {
            log.error("Failed to persist CRDT batch for docId={}, re-queueing {} items", docId, batch.size(), ex);
            DocBuffer buffer = buffers.computeIfAbsent(docId, DocBuffer::new);
            buffer.flushLock.lock();
            try {
                List<PendingDelta> merged = new ArrayList<>(batch.size() + buffer.pending.size());
                merged.addAll(batch);
                merged.addAll(buffer.pending);
                buffer.pending.clear();
                buffer.pending.addAll(merged);
                buffer.pendingBytes = merged.stream().mapToInt(PendingDelta::byteLength).sum();
                buffer.dirty = true;
            } finally {
                buffer.flushLock.unlock();
            }
        }
    }

    @EventListener(ContextClosedEvent.class)
    public void onContextClosed() {
        shutdownAndFlush();
    }

    @PreDestroy
    public void onDestroy() {
        shutdownAndFlush();
    }

    private void shutdownAndFlush() {
        shuttingDown.set(true);
        if (!shutdownFlushed.compareAndSet(false, true)) {
            return;
        }
        log.info("Flushing all pending CRDT persistence buffers before shutdown...");
        flushAllSync();
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(props.getShutdownFlushTimeoutMs(), TimeUnit.MILLISECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            scheduler.shutdownNow();
        }
    }
}
