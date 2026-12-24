package com.syncdoc.backend.websocket;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class LockSessionRegistry {

    private final ConcurrentHashMap<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> userBySession = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<String>> sessionsByDoc = new ConcurrentHashMap<>();

    public void register(WebSocketSession session, String userId) {
        sessions.put(session.getId(), session);
        userBySession.put(session.getId(), userId);
    }

    public void subscribe(String documentId, String sessionId) {
        sessionsByDoc.computeIfAbsent(documentId, d -> ConcurrentHashMap.newKeySet()).add(sessionId);
    }

    public String userIdFor(String sessionId) {
        return userBySession.get(sessionId);
    }

    public WebSocketSession session(String sessionId) {
        return sessions.get(sessionId);
    }

    public Set<String> subscribers(String documentId) {
        return sessionsByDoc.getOrDefault(documentId, Set.of());
    }

    public void unregister(String sessionId) {
        sessions.remove(sessionId);
        userBySession.remove(sessionId);
        sessionsByDoc.values().forEach(set -> set.remove(sessionId));
    }
}
