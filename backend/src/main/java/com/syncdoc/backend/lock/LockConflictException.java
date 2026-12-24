package com.syncdoc.backend.lock;

public class LockConflictException extends RuntimeException {
    private final String code;
    private final LockEntry currentLock;

    public LockConflictException(String code, String message, LockEntry currentLock) {
        super(message);
        this.code = code;
        this.currentLock = currentLock;
    }

    public String getCode() {
        return code;
    }

    public LockEntry getCurrentLock() {
        return currentLock;
    }
}
