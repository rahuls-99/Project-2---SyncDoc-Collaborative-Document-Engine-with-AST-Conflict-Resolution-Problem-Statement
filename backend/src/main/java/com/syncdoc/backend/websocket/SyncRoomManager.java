import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

// Inside SyncRoomManager:
private final ConcurrentHashMap<String, Set<WebSocketSession>> rooms = new ConcurrentHashMap<>();

        public Set<WebSocketSession> sessions(String docId) {
            return rooms.getOrDefault(docId, Set.of());
        }

        public boolean isRoomEmpty(String docId) {
            Set<WebSocketSession> sessions = rooms.get(docId);
            return sessions == null || sessions.isEmpty();
        }

        public void broadcastText(String docId, String jsonPayload, String excludeSessionId) {
            Set<WebSocketSession> sessions = rooms.get(docId);
            if (sessions == null || sessions.isEmpty()) {
                return;
            }
            TextMessage message = new TextMessage(jsonPayload);
            for (WebSocketSession session : sessions) {
                if (!session.isOpen()) {
                    continue;
                }
                if (excludeSessionId != null && excludeSessionId.equals(session.getId())) {
                    continue;
                }
                try {
                    synchronized (session) {
                        session.sendMessage(message);
                    }
                } catch (IOException ignored) {
                    // Stale sessions are cleaned up by afterConnectionClosed
                }
            }
        }

        public void sendText(WebSocketSession session, String jsonPayload) {
            if (session == null || !session.isOpen()) {
                return;
            }
            try {
                synchronized (session) {
                    session.sendMessage(new TextMessage(jsonPayload));
                }
            } catch (IOException ignored) {
            }
        }
