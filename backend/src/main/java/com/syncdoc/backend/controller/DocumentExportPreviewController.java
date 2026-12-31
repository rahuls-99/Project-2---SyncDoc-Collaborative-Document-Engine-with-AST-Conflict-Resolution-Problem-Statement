package com.syncdoc.backend.controller;
import jakarta.servlet.http.HttpServletResponse;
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
    public ResponseEntity<?> exportPdfLegacy(
            @PathVariable("id") String docId,
            HttpServletResponse response
    ) throws Exception {
        return documentExportController.exportDocument(docId, "pdf", response);
    }
}