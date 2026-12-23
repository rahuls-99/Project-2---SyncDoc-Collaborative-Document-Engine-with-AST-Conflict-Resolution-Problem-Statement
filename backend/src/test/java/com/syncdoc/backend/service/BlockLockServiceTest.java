package com.syncdoc.backend.service;
import com.syncdoc.backend.config.BlockLockProperties;
import com.syncdoc.backend.service.BlockLockModels.LockOutcomeStatus;
import com.syncdoc.backend.service.BlockLockModels.LockResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class BlockLockServiceTest {
    private BlockLockService service;
    @BeforeEach
    void setUp() {
        BlockLockProperties props = new BlockLockProperties();
        props.setTtlSeconds(30);
        props.setCleanupIntervalMs(10_000);
        service = new BlockLockService(props);
    }
    @Test
    void crossUserConflictAndOwnershipEnforcement() {
        String docId = "DOC-DF42CEFCDF";
        LockResult grant = service.acquireOrRenew(
                docId, "blk-1", "rahul.test@syncdoc.local", "rahul.test@syncdoc.local", "sess-a");
        assertEquals(LockOutcomeStatus.GRANTED, grant.status());
        assertTrue(grant.stateChanged());
        LockResult conflict = service.acquireOrRenew(
                docId, "blk-1", "rachna.test@syncdoc.local", "rachna.test@syncdoc.local", "sess-b");
        assertEquals(LockOutcomeStatus.CONFLICT, conflict.status());
        assertFalse(conflict.stateChanged());
        LockResult deniedUnlock = service.release(docId, "blk-1", "rachna.test@syncdoc.local");
        assertEquals(LockOutcomeStatus.NOT_OWNER, deniedUnlock.status());
        assertFalse(deniedUnlock.stateChanged());
        LockResult ownerRenew = service.acquireOrRenew(
                docId, "blk-1", "rahul.test@syncdoc.local", "rahul.test@syncdoc.local", "sess-a2");
        assertEquals(LockOutcomeStatus.RENEWED, ownerRenew.status());
        assertTrue(ownerRenew.stateChanged());
        LockResult released = service.release(docId, "blk-1", "rahul.test@syncdoc.local");
        assertEquals(LockOutcomeStatus.RELEASED, released.status());
        assertTrue(released.stateChanged());
        assertTrue(service.snapshot(docId).isEmpty());
    }
    @Test
    void releaseBySessionCleansUpLocksOnDisconnect() {
        String docId = "DOC-DF42CEFCDF";
        service.acquireOrRenew(docId, "blk-a", "user-a", "a@syncdoc.local", "sess-1");
        service.acquireOrRenew(docId, "blk-b", "user-a", "a@syncdoc.local", "sess-1");
        service.acquireOrRenew(docId, "blk-c", "user-b", "b@syncdoc.local", "sess-2");
        List<String> released = service.releaseBySession(docId, "sess-1");
        assertEquals(2, released.size());
        assertEquals(1, service.snapshot(docId).size());
        assertEquals("blk-c", service.snapshot(docId).get(0).blockId());
    }
}