package com.syncdoc.backend.scheduler;

import com.syncdoc.backend.service.BlockLockService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class BlockLockTtlScheduler {

    private final BlockLockService lockService;

    public BlockLockTtlScheduler(BlockLockService lockService) {
        this.lockService = lockService;
    }

    @Scheduled(fixedDelay = 5000)
    public void expireStaleLocks() {
        lockService.sweepExpiredLocks();
    }
}
