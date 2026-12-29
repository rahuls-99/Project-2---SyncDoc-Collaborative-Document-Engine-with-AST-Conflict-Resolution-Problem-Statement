package com.syncdoc.backend.controller;

import java.security.Principal;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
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
    public ResponseEntity<byte[]> exportPdfLegacy(
            @PathVariable("id") String docId,
            @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch,
            Principal principal
    ) {
        return documentExportController.exportDocument(docId, "pdf", ifNoneMatch, principal);
    }
}
