package com.syncdoc.backend.controller;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
@RestController
@RequestMapping("/api/documents")
public class DocumentExportPreviewController {
    private final DocumentExportController documentExportController;
    public DocumentExportPreviewController(DocumentExportController documentExportController) {
        this.documentExportController = documentExportController;
    }
    @GetMapping("/{id}/pdf")
    public ResponseEntity<String> exportPdfLegacy(@PathVariable("id") String docId) {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                .body("Legacy PDF export endpoint is disabled. Use /api/docs/" + docId + "/export?format=html");
    }
}