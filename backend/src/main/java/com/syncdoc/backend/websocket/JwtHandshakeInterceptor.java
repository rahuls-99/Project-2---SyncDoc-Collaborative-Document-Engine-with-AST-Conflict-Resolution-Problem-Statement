package com.syncdoc.backend.websocket;
import com.syncdoc.backend.entity.User;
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
        Optional<User> userOpt = userRepository.findByEmail(email);
        Document doc = docOpt.get();
        if (!isDocumentOwner(doc, email, userOpt.orElse(null))) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        String resolvedUserId = userOpt.map(User::getUserId)
                .filter(id -> id != null && !id.isBlank())
                .orElse(email);
        attributes.put("docId", docId);
        attributes.put("docNumericId", doc.getId());
        attributes.put("userId", resolvedUserId);
        attributes.put("email", email);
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
    private boolean isDocumentOwner(Document doc, String email, User user) {
        String owner = doc.getOwnerUserId();
        if (owner == null || owner.isBlank()) {
            return false;
        }
        if (email != null && owner.equalsIgnoreCase(email)) {
            return true;
        }
        return isOwner(doc, user);
    }
    private boolean isOwner(Document doc, User user) {
        String storedOwner = doc.getOwnerUserId();
        if (storedOwner == null || storedOwner.isBlank() || user == null) {
            return false;
        }
        return storedOwner.equals(user.getUserId())
                || (user.getEmail() != null && storedOwner.equalsIgnoreCase(user.getEmail()))
                || (user.getId() != null && storedOwner.equals(String.valueOf(user.getId())));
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