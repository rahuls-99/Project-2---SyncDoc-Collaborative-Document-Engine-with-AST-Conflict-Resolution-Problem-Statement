package com.syncdoc.backend.controller;

import com.syncdoc.backend.compiler.AstCompileResult;
import com.syncdoc.backend.compiler.AstToHtmlCompilerService;
import com.syncdoc.backend.compiler.HtmlSanitizerService;
import com.syncdoc.backend.config.PdfExportProperties;
import com.syncdoc.backend.dto.DocumentResponse;
import com.syncdoc.backend.service.DocumentService;
import com.syncdoc.backend.service.PdfExportService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/documents")
public class DocumentExportPreviewController {

    private final PdfExportService pdfExportService;
    private final PdfExportProperties pdfProperties;
    private final DocumentService documentService;
    private final AstToHtmlCompilerService astToHtmlCompilerService;
    private final HtmlSanitizerService htmlSanitizerService;

    public DocumentExportPreviewController(
            PdfExportService pdfExportService,
            PdfExportProperties pdfProperties,
            DocumentService documentService,
            AstToHtmlCompilerService astToHtmlCompilerService,
            HtmlSanitizerService htmlSanitizerService
    ) {
        this.pdfExportService = pdfExportService;
        this.pdfProperties = pdfProperties;
        this.documentService = documentService;
        this.astToHtmlCompilerService = astToHtmlCompilerService;
        this.htmlSanitizerService = htmlSanitizerService;
    }

    @GetMapping(value = "/{docId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> exportPdf(
            @PathVariable String docId,
            @RequestParam(defaultValue = "false") boolean download,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch,
            Authentication authentication
    ) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }

        String safeDocId = sanitizeDocId(docId);
        ExportDocumentPayload doc = loadSanitizedDocumentForUser(safeDocId, authentication);

        String etag = "\"pdf-" + sha256Short(safeDocId + ":" + doc.revisionTag() + ":" + sha256Short(doc.sanitizedHtml())) + "\"";
        if (matchesIfNoneMatch(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .header("X-Content-Type-Options", "nosniff")
                    .build();
        }

        byte[] pdfBytes = pdfExportService.renderPdfBytes(doc.title(), doc.sanitizedHtml());

        ContentDisposition disposition = (download || pdfProperties.attachment())
                ? ContentDisposition.attachment().filename(safeDocId + ".pdf").build()
                : ContentDisposition.inline().filename(safeDocId + ".pdf").build();

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(pdfBytes.length)
                .eTag(etag)
                .cacheControl(CacheControl.noCache().cachePrivate().mustRevalidate())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(pdfBytes);
    }

    private ExportDocumentPayload loadSanitizedDocumentForUser(String docId, Authentication auth) {
        DocumentResponse doc = documentService.getDocument(auth.getName(), docId);
        if (doc == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found");
        }

        long revision = doc.getRevision() != null ? doc.getRevision() : 0L;
        String astJson = doc.getContent() != null ? doc.getContent() : "";
        String title = doc.getTitle();
        String revisionTag = doc.getUpdatedAt() != null
                ? doc.getUpdatedAt().toString()
                : String.valueOf(revision);

        AstCompileResult compiled = astToHtmlCompilerService.compile(docId, revision, astJson);
        String sanitizedHtml = htmlSanitizerService.sanitize(compiled.html());

        return new ExportDocumentPayload(title, revisionTag, sanitizedHtml);
    }


    private boolean matchesIfNoneMatch(String ifNoneMatch, String currentEtag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        String normalizedCurrent = normalizeEtag(currentEtag);
        for (String candidate : ifNoneMatch.split(",")) {
            String trimmed = candidate.trim();
            if ("*".equals(trimmed) || normalizeEtag(trimmed).equals(normalizedCurrent)) {
                return true;
            }
        }
        return false;
    }
    private String normalizeEtag(String tag) {
        String s = tag.trim();
        if (s.startsWith("W/")) {
            s = s.substring(2).trim();
        }
        if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) {
            s = s.substring(1, s.length() - 1);
        }
        return s;
    }
    private String sanitizeDocId(String docId) {
        return docId.replaceAll("[^A-Za-z0-9_-]", "");
    }

    private String sha256Short(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public record ExportDocumentPayload(String title, String revisionTag, String sanitizedHtml) {}
}
