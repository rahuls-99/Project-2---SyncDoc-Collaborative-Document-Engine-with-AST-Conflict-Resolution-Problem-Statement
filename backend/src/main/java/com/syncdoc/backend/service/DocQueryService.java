package com.syncdoc.backend.service;

import com.syncdoc.backend.dto.DocDetailResponse;
import com.syncdoc.backend.dto.DocSummaryResponse;
import com.syncdoc.backend.model.Document;
import com.syncdoc.backend.entity.User;
import com.syncdoc.backend.repository.DocumentRepository;
import com.syncdoc.backend.repository.UserRepository;
import com.syncdoc.backend.validation.AstValidationException;
import com.syncdoc.backend.validation.AstValidator;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DocQueryService {

    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final AstValidator astValidator;

    public DocQueryService(
            DocumentRepository documentRepository,
            UserRepository userRepository,
            AstValidator astValidator) {
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.astValidator = astValidator;
    }

    @Transactional
    public DocDetailResponse createDoc(String title, String content) {
        String currentUserId = resolveCurrentUserId();

        String safeTitle = (title == null || title.isBlank()) ? "Untitled Document" : title.trim();
        String normalizedContent = (content == null || content.isBlank())
                ? "{\"id\":\"root\",\"type\":\"doc\",\"children\":[]}"
                : content;

        runValidatorIfAvailable(normalizedContent);

        Document doc = new Document();
        doc.setTitle(safeTitle);
        doc.setContent(normalizedContent);
        doc.setOwnerUserId(currentUserId);
        doc.setRevision(1L);

        Document saved = documentRepository.save(doc);
        return toDetailResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<DocSummaryResponse> listDocs() {
        String currentUserId = resolveCurrentUserId();
        return documentRepository.findAll().stream()
                .filter(d -> currentUserId.equals(d.getOwnerUserId()))
                .map(this::toSummaryResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public DocDetailResponse getDocById(String docId) {
        String currentUserId = resolveCurrentUserId();
        Document doc = documentRepository.findByDocId(docId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Document not found: " + docId));

        if (!currentUserId.equals(doc.getOwnerUserId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You do not have access to document: " + docId);
        }

        return toDetailResponse(doc);
    }

    private void runValidatorIfAvailable(String content) {
        if (astValidator == null) {
            return;
        }
        for (Method method : astValidator.getClass().getMethods()) {
            if (method.getParameterCount() == 1
                    && method.getParameterTypes()[0] == String.class
                    && method.getName().toLowerCase().contains("valid")) {
                try {
                    method.invoke(astValidator, content);
                    return;
                } catch (InvocationTargetException ex) {
                    Throwable cause = ex.getCause();
                    if (cause instanceof AstValidationException astEx) {
                        throw astEx;
                    }
                    if (cause instanceof RuntimeException re) {
                        throw re;
                    }
                    throw new AstValidationException(cause != null ? cause.getMessage() : ex.getMessage());
                } catch (IllegalAccessException ex) {
                    throw new AstValidationException("Failed to invoke AST validator: " + ex.getMessage());
                }
            }
        }
    }

    private DocSummaryResponse toSummaryResponse(Document doc) {
        return new DocSummaryResponse(
                doc.getDocId(),
                doc.getTitle(),
                doc.getOwnerUserId(),
                doc.getRevision(),
                doc.getCreatedAt(),
                doc.getUpdatedAt()
        );
    }

    private DocDetailResponse toDetailResponse(Document doc) {
        String raw = (doc.getContent() == null || doc.getContent().isBlank())
                ? "{\"id\":\"root\",\"type\":\"doc\",\"children\":[]}"
                : doc.getContent();
        Object parsedAst = new JsonParser(raw).parseRoot();
        return new DocDetailResponse(
                doc.getDocId(),
                doc.getTitle(),
                doc.getOwnerUserId(),
                doc.getRevision(),
                parsedAst,
                raw,
                doc.getCreatedAt(),
                doc.getUpdatedAt()
        );
    }

    private String resolveCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getPrincipal() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }

        Object details = auth.getDetails();
        if (details instanceof Map<?, ?> map && map.get("userId") != null) {
            return map.get("userId").toString();
        }

        Object principal = auth.getPrincipal();
        if (principal instanceof Map<?, ?> map && map.get("userId") != null) {
            return map.get("userId").toString();
        }

        return auth.getName();
    }

    private static final class JsonParser {
        private final String src;
        private int pos;

        private JsonParser(String src) {
            this.src = src;
        }

        private Object parseRoot() {
            skipWhitespace();
            Object val = parseValue();
            skipWhitespace();
            if (pos != src.length()) {
                throw new AstValidationException("Unexpected trailing characters in AST JSON");
            }
            return val;
        }

        private Object parseValue() {
            skipWhitespace();
            if (pos >= src.length()) {
                throw new AstValidationException("Unexpected end of AST JSON");
            }
            char c = src.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> expectLiteral("true", Boolean.TRUE);
                case 'f' -> expectLiteral("false", Boolean.FALSE);
                case 'n' -> expectLiteral("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        yield parseNumber();
                    }
                    throw new AstValidationException("Invalid character '" + c + "' in AST JSON");
                }
            };
        }

        private Map<String, Object> parseObject() {
            pos++; // '{'
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < src.length()) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                if (pos >= src.length() || src.charAt(pos) != ':') {
                    throw new AstValidationException("Expected ':' after key '" + key + "'");
                }
                pos++; // ':'
                Object value = parseValue();
                map.put(key, value);
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == '}') {
                    pos++;
                    return map;
                } else {
                    throw new AstValidationException("Expected ',' or '}' in AST JSON object");
                }
            }
            throw new AstValidationException("Unterminated object in AST JSON");
        }

        private List<Object> parseArray() {
            pos++; // '['
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < src.length()) {
                list.add(parseValue());
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                } else if (pos < src.length() && src.charAt(pos) == ']') {
                    pos++;
                    return list;
                } else {
                    throw new AstValidationException("Expected ',' or ']' in AST JSON array");
                }
            }
            throw new AstValidationException("Unterminated array in AST JSON");
        }

        private String parseString() {
            if (pos >= src.length() || src.charAt(pos) != '"') {
                throw new AstValidationException("Expected '\"' for string in AST JSON");
            }
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= src.length()) {
                        throw new AstValidationException("Invalid escape in AST JSON string");
                    }
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case '/' -> sb.append('/');
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > src.length()) {
                                throw new AstValidationException("Invalid unicode escape in AST JSON");
                            }
                            String hex = src.substring(pos, pos + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            pos += 4;
                        }
                        default -> throw new AstValidationException("Unsupported escape \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new AstValidationException("Unterminated string in AST JSON");
        }

        private Number parseNumber() {
            int start = pos;
            if (src.charAt(pos) == '-') {
                pos++;
            }
            while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                pos++;
            }
            boolean isFloat = false;
            if (pos < src.length() && src.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                    pos++;
                }
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            String numStr = src.substring(start, pos);
            try {
                if (isFloat) {
                    return Double.parseDouble(numStr);
                }
                long val = Long.parseLong(numStr);
                if (val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE) {
                    return (int) val;
                }
                return val;
            } catch (NumberFormatException ex) {
                throw new AstValidationException("Invalid number '" + numStr + "' in AST JSON");
            }
        }

        private Object expectLiteral(String literal, Object value) {
            if (src.startsWith(literal, pos)) {
                pos += literal.length();
                return value;
            }
            throw new AstValidationException("Invalid literal in AST JSON");
        }

        private void skipWhitespace() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }
    }
    private boolean isOwner(Document doc, User user) {
        String storedOwner = doc.getOwnerUserId();
        if (storedOwner == null || storedOwner.isBlank()) {
            return false;
        }
        return storedOwner.equals(user.getUserId())
                || storedOwner.equalsIgnoreCase(user.getEmail())
                || storedOwner.equals(String.valueOf(user.getId()));
    }
    private User resolveCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null || auth.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthenticated request");
        }
        return userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user not found"));
    }
}