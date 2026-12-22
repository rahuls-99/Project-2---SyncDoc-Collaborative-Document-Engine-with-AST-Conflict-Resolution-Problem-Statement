package com.syncdoc.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "syncdoc.crdt.persistence")
public class CrdtPersistenceProperties {

    private long maxDebounceMs = 1750L;
    private int maxBatchBytes = 65536;
    private int maxBatchUpdates = 25;
    private int workerThreads = 2;
    private long shutdownFlushTimeoutMs = 10000L;

    public long getMaxDebounceMs() {
        return maxDebounceMs;
    }

    public void setMaxDebounceMs(long maxDebounceMs) {
        this.maxDebounceMs = maxDebounceMs;
    }

    public int getMaxBatchBytes() {
        return maxBatchBytes;
    }

    public void setMaxBatchBytes(int maxBatchBytes) {
        this.maxBatchBytes = maxBatchBytes;
    }

    public int getMaxBatchUpdates() {
        return maxBatchUpdates;
    }

    public void setMaxBatchUpdates(int maxBatchUpdates) {
        this.maxBatchUpdates = maxBatchUpdates;
    }

    public int getWorkerThreads() {
        return workerThreads;
    }

    public void setWorkerThreads(int workerThreads) {
        this.workerThreads = workerThreads;
    }

    public long getShutdownFlushTimeoutMs() {
        return shutdownFlushTimeoutMs;
    }

    public void setShutdownFlushTimeoutMs(long shutdownFlushTimeoutMs) {
        this.shutdownFlushTimeoutMs = shutdownFlushTimeoutMs;
    }
}
