package com.syncdoc.backend.lock;

public enum LockEventType {
    LOCKED,
    RENEWED,
    RELEASED,
    EXPIRED,
    RESYNC_REQUIRED
}
