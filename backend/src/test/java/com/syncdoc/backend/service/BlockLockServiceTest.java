package com.syncdoc.backend.service;

import com.syncdoc.backend.lock.BlockLockRegistry;
import com.syncdoc.backend.lock.LockConflictException;
import com.syncdoc.backend.lock.LockEntry;
import com.syncdoc.backend.websocket.LockEventBroadcaster;
import com.syncdoc.backend.websocket.LockSessionRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlockLockServiceTest {

    private BlockLockService service;

    @BeforeEach
    void setUp() {
        BlockLockRegistry registry = new BlockLockRegistry();
        LockSessionRegistry sessionRegistry = new LockSessionRegistry();
        LockEventBroadcaster broadcaster = new LockEventBroadcaster(sessionRegistry, new ObjectMapper());
        service = new BlockLockService(registry, broadcaster);
    }

    @Test
    void acquireHeartbeatAndReleaseBySession() {
        LockEntry lock = service.acquireLock("doc-1", "block-1", "user-a", "sess-1", false);
        assertEquals("user-a", lock.ownerId());

        assertThrows(LockConflictException.class, () ->
                service.acquireLock("doc-1", "block-1", "user-b", "sess-2", false));

        LockEntry renewed = service.heartbeatRenew("doc-1", "block-1", "user-a", "sess-1", lock.lockToken());
        assertEquals(lock.version() + 1, renewed.version());

        service.releaseLocksForSession("sess-1", "TEST_DISCONNECT");
        List<LockEntry> snapshot = service.getSnapshot("doc-1");
        assertTrue(snapshot.isEmpty());
    }
}
