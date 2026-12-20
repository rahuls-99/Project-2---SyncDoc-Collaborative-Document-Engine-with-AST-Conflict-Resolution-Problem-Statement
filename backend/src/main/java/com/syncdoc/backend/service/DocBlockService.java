package com.syncdoc.backend.service;
import com.syncdoc.backend.dto.AddBlockRequest;
import com.syncdoc.backend.dto.BlockMutationResponse;
import com.syncdoc.backend.dto.DeleteBlockRequest;
import com.syncdoc.backend.dto.UpdateBlockRequest;
import com.syncdoc.backend.model.Document;
import com.syncdoc.backend.entity.User;
import com.syncdoc.backend.repository.DocumentRepository;
import com.syncdoc.backend.repository.UserRepository;
import com.syncdoc.backend.validation.AstValidationException;
import com.syncdoc.backend.validation.AstValidator;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
@Service
public class DocBlockService {
    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final AstValidator astValidator;
    private final ObjectMapper objectMapper;
    public DocBlockService(
            DocumentRepository documentRepository,
            UserRepository userRepository,
            AstValidator astValidator,
            ObjectMapper objectMapper) {
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.astValidator = astValidator;
        this.objectMapper = objectMapper;
    }
    @Transactional
    @SuppressWarnings("unchecked")
    public BlockMutationResponse addBlock(String docId, AddBlockRequest request, Long ifMatchVersion) {
        Document doc = loadOwnedDocument(docId);
        Long expectedVersion = ifMatchVersion != null ? ifMatchVersion : (request != null ? request.version() : null);
        verifyVersionIfProvided(doc, expectedVersion);
        if (request == null || request.block() == null) {
            throw new AstValidationException("Request 'block' is required");
        }
        Map<String, Object> newBlock = objectMapper.convertValue(request.block(), Map.class);
        if (newBlock == null || newBlock.isEmpty()) {
            throw new AstValidationException("Request 'block' must be a valid JSON object");
        }
        newBlock.putIfAbsent("children", new ArrayList<>());
        Map<String, Object> root = parseRootMap(doc.getContent());
        String parentId = (request.parentId() == null || request.parentId().isBlank())
                ? "root"
                : request.parentId().trim();
        Map<String, Object> parentNode = findNodeById(root, parentId);
        if (parentNode == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Parent block not found: " + parentId);
        }
        List<Object> children = ensureChildrenList(parentNode);
        children.add(newBlock);
        Object idVal = newBlock.get("id");
        String newBlockId = idVal != null ? String.valueOf(idVal) : null;
        return persistMutatedAst(doc, root, newBlockId);
    }
    @Transactional
    @SuppressWarnings("unchecked")
    public BlockMutationResponse updateBlock(
            String docId,
            String queryBlockId,
            UpdateBlockRequest request,
            Long ifMatchVersion) {
        Document doc = loadOwnedDocument(docId);
        Long expectedVersion = ifMatchVersion != null ? ifMatchVersion : (request != null ? request.version() : null);
        verifyVersionIfProvided(doc, expectedVersion);
        String targetBlockId = (queryBlockId != null && !queryBlockId.isBlank())
                ? queryBlockId.trim()
                : (request != null ? request.blockId() : null);
        if (targetBlockId == null || targetBlockId.isBlank()) {
            throw new AstValidationException("Target blockId is required");
        }
        if (request == null) {
            throw new AstValidationException("Update request body is required");
        }
        Map<String, Object> root = parseRootMap(doc.getContent());
        Map<String, Object> targetNode = findNodeById(root, targetBlockId);
        if (targetNode == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Block not found: " + targetBlockId);
        }
        if (request.type() != null && !request.type().isBlank()) {
            targetNode.put("type", request.type().trim());
        }
        if (request.text() != null) {
            targetNode.put("text", request.text());
        }
        if (request.language() != null) {
            targetNode.put("language", request.language());
        }
        if (request.level() != null) {
            targetNode.put("level", request.level());
        }
        if (request.children() != null) {
            List<Object> updatedChildren = objectMapper.convertValue(request.children(), List.class);
            targetNode.put("children", updatedChildren);
        }
        return persistMutatedAst(doc, root, targetBlockId);
    }
    @Transactional
    public BlockMutationResponse deleteBlock(
            String docId,
            String queryBlockId,
            DeleteBlockRequest request,
            Long ifMatchVersion) {
        Document doc = loadOwnedDocument(docId);
        Long expectedVersion = ifMatchVersion != null ? ifMatchVersion : (request != null ? request.version() : null);
        verifyVersionIfProvided(doc, expectedVersion);
        String targetBlockId = (queryBlockId != null && !queryBlockId.isBlank())
                ? queryBlockId.trim()
                : (request != null ? request.blockId() : null);
        if (targetBlockId == null || targetBlockId.isBlank()) {
            throw new AstValidationException("Target blockId is required");
        }
        Map<String, Object> root = parseRootMap(doc.getContent());
        Object rootIdObj = root.get("id");
        String rootId = rootIdObj != null ? String.valueOf(rootIdObj) : "root";
        if (targetBlockId.equals(rootId) || "root".equals(targetBlockId)) {
            throw new AstValidationException("Root node cannot be deleted");
        }
        boolean removed = removeNodeById(root, targetBlockId);
        if (!removed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Block not found: " + targetBlockId);
        }
        return persistMutatedAst(doc, root, targetBlockId);
    }
    private BlockMutationResponse persistMutatedAst(Document doc, Map<String, Object> root, String affectedBlockId) {
        String serializedAst;
        try {
            serializedAst = objectMapper.writeValueAsString(root);
        } catch (Exception ex) {
            throw new AstValidationException("Failed to serialize updated AST: " + ex.getMessage());
        }
        astValidator.validateContent(serializedAst);
        doc.setContent(serializedAst);
        Long nextRevision = (doc.getRevision() == null ? 0L : doc.getRevision()) + 1L;
        doc.setRevision(nextRevision);
        try {
            Document saved = documentRepository.saveAndFlush(doc);
            JsonNode parsedAst = objectMapper.readTree(saved.getContent());
            return new BlockMutationResponse(
                    saved.getDocId(),
                    affectedBlockId,
                    saved.getVersion(),
                    saved.getRevision(),
                    parsedAst,
                    saved.getUpdatedAt()
            );
        } catch (ObjectOptimisticLockingFailureException ex) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Document version conflict. Fetch latest document version and retry.");
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AstValidationException("Error persisting updated AST: " + ex.getMessage());
        }
    }
    private void verifyVersionIfProvided(Document doc, Long expectedVersion) {
        if (expectedVersion == null) {
            return;
        }
        Long currentVersion = doc.getVersion() == null ? 0L : doc.getVersion();
        if (!expectedVersion.equals(currentVersion)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Version mismatch: expected " + expectedVersion + ", current is " + currentVersion);
        }
    }
    private Document loadOwnedDocument(String docId) {
        String currentUserId = resolveCurrentUserId();
        Document doc = documentRepository.findByDocId(docId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Document not found: " + docId));
        if (!currentUserId.equals(doc.getOwnerUserId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You do not have access to document: " + docId);
        }
        return doc;
    }
    @SuppressWarnings("unchecked")
    private Map<String, Object> parseRootMap(String content) {
        if (content == null || content.isBlank()) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("id", "root");
            fallback.put("type", "doc");
            fallback.put("children", new ArrayList<>());
            return fallback;
        }
        try {
            return objectMapper.readValue(content, Map.class);
        } catch (Exception ex) {
            throw new AstValidationException("Invalid AST JSON in document: " + ex.getMessage());
        }
    }
    @SuppressWarnings("unchecked")
    private Map<String, Object> findNodeById(Map<String, Object> current, String targetId) {
        if (current == null) {
            return null;
        }
        Object idObj = current.get("id");
        if (idObj != null && targetId.equals(String.valueOf(idObj))) {
            return current;
        }
        Object childrenObj = current.get("children");
        if (childrenObj instanceof List<?> childrenList) {
            for (Object childObj : childrenList) {
                if (childObj instanceof Map<?, ?> childMap) {
                    Map<String, Object> match = findNodeById((Map<String, Object>) childMap, targetId);
                    if (match != null) {
                        return match;
                    }
                }
            }
        }
        return null;
    }
    @SuppressWarnings("unchecked")
    private List<Object> ensureChildrenList(Map<String, Object> node) {
        Object childrenObj = node.get("children");
        if (childrenObj instanceof List<?> list) {
            List<Object> mutableList = new ArrayList<>(list);
            node.put("children", mutableList);
            return mutableList;
        }
        List<Object> newList = new ArrayList<>();
        node.put("children", newList);
        return newList;
    }
    @SuppressWarnings("unchecked")
    private boolean removeNodeById(Map<String, Object> current, String targetId) {
        Object childrenObj = current.get("children");
        if (childrenObj instanceof List<?> childrenList) {
            List<Object> mutableList = new ArrayList<>(childrenList);
            for (int i = 0; i < mutableList.size(); i++) {
                Object childObj = mutableList.get(i);
                if (childObj instanceof Map<?, ?> childMap) {
                    Map<String, Object> typedChild = (Map<String, Object>) childMap;
                    Object idObj = typedChild.get("id");
                    if (idObj != null && targetId.equals(String.valueOf(idObj))) {
                        mutableList.remove(i);
                        current.put("children", mutableList);
                        return true;
                    }
                    if (removeNodeById(typedChild, targetId)) {
                        current.put("children", mutableList);
                        return true;
                    }
                }
            }
        }
        return false;
    }
    private String resolveCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getPrincipal() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }
        return auth.getName();
    }
}