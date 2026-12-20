package com.syncdoc.backend.service;

import com.syncdoc.backend.dto.CreateDocumentRequest;
import com.syncdoc.backend.dto.DocumentResponse;
import com.syncdoc.backend.dto.UpdateDocumentRequest;
import com.syncdoc.backend.entity.User;
import com.syncdoc.backend.model.Document;
import com.syncdoc.backend.repository.DocumentRepository;
import com.syncdoc.backend.repository.UserRepository;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;

    public DocumentService(DocumentRepository documentRepository, UserRepository userRepository) {
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
    }

    private User resolveUser(String principalEmail) {
        return userRepository.findByEmail(principalEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user not found"));
    }

    private String resolveOwnerUserId(String principalEmail) {
        return resolveUser(principalEmail).getUserId();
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

    private Document findOwnedDocument(String docId, User user) {
        Document doc = documentRepository.findByDocId(docId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
        if (!isOwner(doc, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this document");
        }
        return doc;
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> listDocuments(String principalEmail) {
        String ownerUserId = resolveOwnerUserId(principalEmail);
        return documentRepository.findByOwnerUserIdOrderByUpdatedAtDesc(ownerUserId)
                .stream()
                .map(DocumentResponse::fromEntity)
                .toList();
    }

    @Transactional
    public DocumentResponse createDocument(String principalEmail, CreateDocumentRequest request) {
        String ownerUserId = resolveOwnerUserId(principalEmail);

        Document doc = new Document();
        doc.setTitle(request.getTitle().trim());
        doc.setContent(request.getContent() != null ? request.getContent() : "");
        doc.setRevision(1L);
        doc.setOwnerUserId(ownerUserId);

        Document saved = documentRepository.save(doc);
        return DocumentResponse.fromEntity(saved);
    }

    @Transactional(readOnly = true)
    public DocumentResponse getDocument(String principalEmail, String docId) {
        User user = resolveUser(principalEmail);
        Document doc = findOwnedDocument(docId, user);
        return DocumentResponse.fromEntity(doc);
    }

    @Transactional
    public DocumentResponse updateDocument(String principalEmail, String docId, UpdateDocumentRequest request) {
        User user = resolveUser(principalEmail);
        Document doc = findOwnedDocument(docId, user);

        if (request.getTitle() != null && !request.getTitle().isBlank()) {
            doc.setTitle(request.getTitle().trim());
        }
        if (request.getContent() != null) {
            doc.setContent(request.getContent());
        }

        long currentRev = doc.getRevision() != null ? doc.getRevision() : 1L;
        doc.setRevision(currentRev + 1L);

        Document updated = documentRepository.save(doc);
        return DocumentResponse.fromEntity(updated);
    }

    @Transactional
    public void deleteDocument(String principalEmail, String docId) {
        User user = resolveUser(principalEmail);
        Document doc = findOwnedDocument(docId, user);
        documentRepository.delete(doc);
    }
}
