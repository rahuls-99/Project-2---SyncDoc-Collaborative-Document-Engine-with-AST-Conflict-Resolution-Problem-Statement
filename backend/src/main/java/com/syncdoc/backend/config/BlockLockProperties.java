package com.syncdoc.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "syncdoc.lock")
public class BlockLockProperties {

    /** Time-to-live for an active block lock in seconds. */
    private long ttlSeconds = 30;

    /** Interval between background TTL cleanup sweeps in milliseconds. */
    private long cleanupIntervalMs = 10_000;

    public long getTtlSeconds() {
        return ttlSeconds;
    }

    public void setTtlSeconds(long ttlSeconds) {
        this.ttlSeconds = ttlSeconds;
    }

    public long getCleanupIntervalMs() {
        return cleanupIntervalMs;
    }

    public void setCleanupIntervalMs(long cleanupIntervalMs) {
        this.cleanupIntervalMs = cleanupIntervalMs;
    }
}
