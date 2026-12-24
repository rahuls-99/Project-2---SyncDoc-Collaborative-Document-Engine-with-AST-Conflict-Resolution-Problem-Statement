package com.syncdoc.backend.lock;

public record LockKey(String documentId, String blockId) {
    public String asString() {
        return documentId + ":" + blockId;
    }
}
