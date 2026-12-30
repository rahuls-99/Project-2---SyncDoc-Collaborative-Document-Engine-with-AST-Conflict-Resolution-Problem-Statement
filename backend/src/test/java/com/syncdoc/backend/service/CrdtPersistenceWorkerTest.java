package com.syncdoc.backend.service;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import com.syncdoc.backend.config.CrdtPersistenceProperties;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
@ExtendWith(MockitoExtension.class)
class CrdtPersistenceWorkerTest {
    @Mock
    private DocUpdatePersistenceService persistenceService;
    private CrdtPersistenceWorker worker;
    @BeforeEach
    void setUp() {
        CrdtPersistenceProperties props = new CrdtPersistenceProperties();
        props.setMaxDebounceMs(5000L);
        props.setShutdownFlushTimeoutMs(2000L);
        worker = new CrdtPersistenceWorker(persistenceService, props);
    }
    @AfterEach
    void tearDown() {
        worker.onDestroy();
    }
    @Test
    void flushOnLastDisconnectFlushesBufferedDeltas() {
        worker.enqueue("DOC-1", new byte[]{9}, "u1", "u1@example.com", "s1", "r1");
        worker.flushOnLastDisconnect("DOC-1");
        verify(persistenceService, times(1)).persistBatch(eq("DOC-1"), anyList());
    }
    @Test
    void flushFailureRequeuesBatchForLaterFlush() {
        doThrow(new RuntimeException("db down"))
                .doReturn(List.of())
                .when(persistenceService)
                .persistBatch(eq("DOC-2"), anyList());
        worker.enqueue("DOC-2", new byte[]{7}, "u1", "u1@example.com", "s2", "r2");
        worker.flushDoc("DOC-2");
        worker.flushDoc("DOC-2");
        verify(persistenceService, times(2)).persistBatch(eq("DOC-2"), anyList());
    }
}