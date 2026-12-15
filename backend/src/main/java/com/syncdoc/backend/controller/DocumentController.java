package com.syncdoc.backend.controller;

import com.syncdoc.backend.dto.CreateDocumentRequest;
import com.syncdoc.backend.dto.DocumentResponse;
import com.syncdoc.backend.dto.UpdateDocumentRequest;
import com.syncdoc.backend.service.DocumentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping
    public ResponseEntity<List<DocumentResponse>> listDocuments(Authentication authentication) {
        return ResponseEntity.ok(documentService.listDocuments(authentication.getName()));
    }

    @PostMapping
    public ResponseEntity<DocumentResponse> createDocument(
            Authentication authentication,
            @Valid @RequestBody CreateDocumentRequest request) {
        DocumentResponse created = documentService.createDocument(authentication.getName(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{docId}")
    public ResponseEntity<DocumentResponse> getDocument(
            Authentication authentication,
            @PathVariable String docId) {
        return ResponseEntity.ok(documentService.getDocument(authentication.getName(), docId));
    }

    @PutMapping("/{docId}")
    public ResponseEntity<DocumentResponse> updateDocument(
            Authentication authentication,
            @PathVariable String docId,
            @Valid @RequestBody UpdateDocumentRequest request) {
        return ResponseEntity.ok(documentService.updateDocument(authentication.getName(), docId, request));
    }

    @DeleteMapping("/{docId}")
    public ResponseEntity<Void> deleteDocument(
            Authentication authentication,
            @PathVariable String docId) {
        documentService.deleteDocument(authentication.getName(), docId);
        return ResponseEntity.noContent().build();
    }
}
