package com.syncdoc.backend.websocket;
import java.time.Instant;
public record CursorPresenceState(
        String documentId,
        String blockId,
        String userId,
        String displayName,
        int anchor,
        int focus,
        String color,
        long updatedAt
) {
    public static CursorPresenceState of(
            String documentId,
            String blockId,
            String userId,
            String displayName,
            int anchor,
            int focus,
            String color
    ) {
        return new CursorPresenceState(
                documentId,
                blockId,
                userId,
                displayName,
                Math.max(0, anchor),
                Math.max(0, focus),
                normalizeColor(color, userId),
                Instant.now().toEpochMilli()
        );
    }
    private static String normalizeColor(String raw, String userId) {
        if (raw != null && raw.matches("^#[0-9a-fA-F]{6}$")) {
            return raw.toUpperCase();
        }
        String[] palette = {"#2563EB", "#DC2626", "#059669", "#D97706", "#7C3AED", "#DB2777"};
        int idx = Math.abs((userId == null ? "" : userId).hashCode()) % palette.length;
        return palette[idx];
    }
}
