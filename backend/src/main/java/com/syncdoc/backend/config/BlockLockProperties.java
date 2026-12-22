package com.syncdoc.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "syncdoc.locks")
public record BlockLockProperties(
        long ttlMillis,
        long sweepIntervalMillis
) {
    public BlockLockProperties {
        if (ttlMillis <= 0) {
            ttlMillis = 30_000L;
        }
        if (sweepIntervalMillis <= 0) {
            sweepIntervalMillis = 15_000L;
        }
    }
}
