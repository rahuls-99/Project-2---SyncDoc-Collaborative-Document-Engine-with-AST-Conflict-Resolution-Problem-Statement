package com.syncdoc.backend.controller;
import com.syncdoc.backend.service.DocumentExportService;
import com.syncdoc.backend.service.DocumentExportService.ExportPayload;
import java.security.Principal;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
@RestController
@PreAuthorize("isAuthenticated()")
public class DocumentExportController {
    private final DocumentExportService documentExportService;
    public DocumentExportController(DocumentExportService documentExportService) {
        this.documentExportService = documentExportService;
    }
    @GetMapping("/api/docs/{id}/export")
    public ResponseEntity<byte[]> exportDocument(
            @PathVariable("id") String docId,
            @RequestParam(name = "format", defaultValue = "pdf") String format,
            @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch,
            Principal principal) {
        String actor = principal != null ? principal.getName() : "";
        ExportPayload payload = documentExportService.exportDocument(docId, format, actor, ifNoneMatch);
        return toResponseEntity(payload);
    }
    public ResponseEntity<byte[]> exportPdfForLegacyRoute(
            String docId,
            String ifNoneMatch,
            Principal principal) {
        String actor = principal != null ? principal.getName() : "";
        ExportPayload payload = documentExportService.exportDocument(docId, "pdf", actor, ifNoneMatch);
        return toResponseEntity(payload);
    }
    private ResponseEntity<byte[]> toResponseEntity(ExportPayload payload) {
        HttpHeaders headers = new HttpHeaders();
        headers.setETag(payload.etag());
        headers.set(HttpHeaders.CACHE_CONTROL, DocumentExportService.cacheControlHeader());
        headers.set(HttpHeaders.VARY, DocumentExportService.varyHeader());
        headers.set("X-Content-Type-Options", "nosniff");
        if (payload.notModified()) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).headers(headers).build();
        }
        headers.set(
                HttpHeaders.CONTENT_DISPOSITION,
                DocumentExportService.contentDispositionAttachment(payload.filename()));
        headers.setContentType(MediaType.parseMediaType(payload.format().mediaType()));
        return ResponseEntity.ok()
                .headers(headers)
                .cacheControl(CacheControl.noStore().cachePrivate().mustRevalidate())
                .body(payload.body());
    }
}