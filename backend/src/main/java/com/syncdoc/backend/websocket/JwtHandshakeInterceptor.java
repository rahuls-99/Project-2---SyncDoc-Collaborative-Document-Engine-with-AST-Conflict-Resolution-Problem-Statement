package com.syncdoc.backend.websocket;
import com.syncdoc.backend.model.Document;
import com.syncdoc.backend.repository.DocumentRepository;
import com.syncdoc.backend.repository.UserRepository;
import com.syncdoc.backend.security.JwtService;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
@Component
public class JwtHandshakeInterceptor implements HandshakeInterceptor {
    private final JwtService jwtService;
    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    public JwtHandshakeInterceptor(
            JwtService jwtService,
            DocumentRepository documentRepository,
            UserRepository userRepository) {
        this.jwtService = jwtService;
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
    }
    @Override
    public boolean beforeHandshake(
            @NonNull ServerHttpRequest request,
            @NonNull ServerHttpResponse response,
            @NonNull WebSocketHandler wsHandler,
            @NonNull Map<String, Object> attributes) {
        String docId = extractDocId(request.getURI());
        String token = extractToken(request);
        if (docId == null || docId.isBlank() || token == null) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        String email;
        try {
            email = jwtService.extractEmail(token);
        } catch (Exception ex) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        if (email == null || !jwtService.isTokenValid(token, email)) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        Optional<Document> docOpt = documentRepository.findByDocId(docId);
        if (docOpt.isEmpty()) {
            response.setStatusCode(HttpStatus.NOT_FOUND);
            return false;
        }
        if (!isDocumentOwner(docOpt.get(), email)) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        attributes.put("docId", docId);
        attributes.put("docNumericId", docOpt.get().getId());
        attributes.put("userEmail", email);
        return true;
    }
    @Override
    public void afterHandshake(
            @NonNull ServerHttpRequest request,
            @NonNull ServerHttpResponse response,
            @NonNull WebSocketHandler wsHandler,
            Exception exception) {
    }
    private boolean isDocumentOwner(Document doc, String email) {
        String owner = doc.getOwnerUserId();
        if (owner == null || owner.isBlank()) {
            return false;
        }
        if (owner.equalsIgnoreCase(email)) {
            return true;
        }
        return userRepository.findByEmail(email)
                .map(user -> owner.equals(user.getUserId())
                        || owner.equals(String.valueOf(user.getId()))
                        || owner.equalsIgnoreCase(user.getEmail()))
                .orElse(false);
    }
    private String extractDocId(URI uri) {
        if (uri == null) {
            return null;
        }
        String path = uri.getPath();
        int idx = path.lastIndexOf('/');
        if (idx < 0 || idx == path.length() - 1) {
            return null;
        }
        return path.substring(idx + 1);
    }
    private String extractToken(ServerHttpRequest request) {
        String authHeader = request.getHeaders().getFirst("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7);
        }
        String query = request.getURI().getQuery();
        if (query == null) {
            return null;
        }
        for (String pair : query.split("&")) {
            if (pair.startsWith("token=")) {
                return URLDecoder.decode(pair.substring(6), StandardCharsets.UTF_8);
            }
        }
        return null;
    }
}
