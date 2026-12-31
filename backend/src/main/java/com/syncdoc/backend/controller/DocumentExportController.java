package com.syncdoc.backend.controller;

import com.syncdoc.backend.service.DocumentExportService;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/docs")
public class DocumentExportController {

    private final DocumentExportService exportService;

    public DocumentExportController(DocumentExportService exportService) {
        this.exportService = exportService;
    }

    @GetMapping("/{id}/export")
    public ResponseEntity<String> exportHtml(
            @PathVariable("id") String documentId,
            @RequestParam(name = "format", defaultValue = "pdf") String format
    ) {
        String safeId = documentId.replaceAll("[^a-zA-Z0-9_-]", "");
        if (!"html".equalsIgnoreCase(format)) {
            return ResponseEntity.badRequest().build();
        }
        String html = exportService.exportHtml(documentId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeId + ".html\"")
                .contentType(new MediaType("text", "html", StandardCharsets.UTF_8))
                .body(html);
    }

    @GetMapping(value = "/{id}/export", params = "format=pdf")
    public void exportPdf(
            @PathVariable("id") String documentId,
            HttpServletResponse response
    ) throws Exception {
        String safeId = documentId.replaceAll("[^a-zA-Z0-9_-]", "");
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(MediaType.APPLICATION_PDF_VALUE);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + safeId + ".pdf\"");
        exportService.streamPdf(documentId, response.getOutputStream());
    }
}
