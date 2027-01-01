package com.syncdoc.backend.exception;

public class LockConflictException extends RuntimeException {
    public LockConflictException(String message) {
        super(message);
    }
}
