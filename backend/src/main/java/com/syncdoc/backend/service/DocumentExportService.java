package com.syncdoc.backend.service;

import com.syncdoc.backend.compiler.AstCompileResult;
import com.syncdoc.backend.compiler.AstToHtmlCompilerService;
import com.syncdoc.backend.compiler.HtmlSanitizerService;
import com.syncdoc.backend.config.PdfExportProperties;
import com.syncdoc.backend.exception.PdfExportException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class DocumentExportService {

    public enum ExportFormat {
        PDF("pdf", "application/pdf", "pdf"),
        HTML("html", "text/html; charset=UTF-8", "html");

        private final String queryValue;
        private final String mediaType;
        private final String extension;

        ExportFormat(String queryValue, String mediaType, String extension) {
            this.queryValue = queryValue;
            this.mediaType = mediaType;
            this.extension = extension;
        }

        public String queryValue() {
            return queryValue;
        }

        public String mediaType() {
            return mediaType;
        }

        public String extension() {
            return extension;
        }

        public static ExportFormat fromQueryParam(String rawFormat) {
            if (rawFormat == null || rawFormat.isBlank()) {
                throw new IllegalArgumentException("Unsupported export format: must be 'pdf' or 'html'");
            }
            return switch (rawFormat.trim().toLowerCase(Locale.ROOT)) {
                case "pdf" -> PDF;
                case "html" -> HTML;
                default -> throw new IllegalArgumentException(
                        "Unsupported export format '" + rawFormat + "': expected 'pdf' or 'html'");
            };
        }
    }

    public record ExportPayload(
            ExportFormat format,
            byte[] body,
            String filename,
            String etag,
            boolean notModified
    ) {}

    private final DocumentService documentService;
    private final AstToHtmlCompilerService astToHtmlCompilerService;
    private final HtmlSanitizerService htmlSanitizerService;
    private final PdfExportService pdfExportService;
    private final PdfExportProperties pdfExportProperties;

    public DocumentExportService(
            DocumentService documentService,
            AstToHtmlCompilerService astToHtmlCompilerService,
            HtmlSanitizerService htmlSanitizerService,
            PdfExportService pdfExportService,
            PdfExportProperties pdfExportProperties) {
        this.documentService = documentService;
        this.astToHtmlCompilerService = astToHtmlCompilerService;
        this.htmlSanitizerService = htmlSanitizerService;
        this.pdfExportService = pdfExportService;
        this.pdfExportProperties = pdfExportProperties;
    }

    public ExportPayload exportDocument(
            String docId,
            String rawFormat,
            String principalName,
            String ifNoneMatchHeader) {
        ExportFormat format = ExportFormat.fromQueryParam(rawFormat);
        var document = documentService.getDocument(principalName, docId);
        String title = extractTitle(document, docId);
        long revision = extractRevision(document);
        String sanitizedHtml = compileAndSanitize(document, docId, revision, title);
        String etag = buildScopedETag(format, docId, revision, sanitizedHtml);
        if (matchesIfNoneMatch(ifNoneMatchHeader, etag)) {
            return new ExportPayload(format, new byte[0], null, etag, true);
        }
        String filename = sanitizeFilenameSlug(title, docId) + "." + format.extension();
        byte[] body = switch (format) {
            case HTML -> sanitizedHtml.getBytes(StandardCharsets.UTF_8);
            case PDF -> {
                byte[] pdfBytes = pdfExportService.renderPdfBytes(title, sanitizedHtml);
                if (pdfBytes == null || pdfBytes.length == 0) {
                    throw new PdfExportException(
                            HttpStatus.INTERNAL_SERVER_ERROR,
                            "EXPORT_FAILED",
                            "OpenPDF returned an empty document for " + docId);
                }
                yield pdfBytes;
            }
        };
        return new ExportPayload(format, body, filename, etag, false);
    }

    private String compileAndSanitize(Object document, String docId, long revision, String title) {
        String astJson = extractAstJson(document);
        AstCompileResult compiled = astToHtmlCompilerService.compile(docId, revision, astJson);
        String rawHtml = extractCompiledHtml(compiled);
        return htmlSanitizerService.sanitize(rawHtml);
    }

    private String extractAstJson(Object document) {
        for (String methodName : new String[]{
                "getAstJson",
                "getContent",
                "getRawContent",
                "getContentJson",
                "getDocumentJson",
                "getBody"
        }) {
            try {
                Object val = document.getClass().getMethod(methodName).invoke(document);
                if (val != null) {
                    return val.toString();
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return "{}";
    }

    private String extractCompiledHtml(AstCompileResult compiled) {
        if (compiled == null) {
            return "";
        }
        for (String methodName : new String[]{"html", "getHtml"}) {
            try {
                Object val = compiled.getClass().getMethod(methodName).invoke(compiled);
                if (val != null) {
                    return val.toString();
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return compiled.toString();
    }

    private String buildScopedETag(ExportFormat format, String docId, long revision, String sanitizedHtml) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(format.queryValue().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            digest.update(docId.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            digest.update(Long.toString(revision).getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            digest.update(sanitizedHtml.getBytes(StandardCharsets.UTF_8));
            String hex = HexFormat.of().formatHex(digest.digest()).substring(0, 16);
            return "\"" + format.queryValue() + "-" + hex + "\"";
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static boolean matchesIfNoneMatch(String ifNoneMatchHeader, String currentQuotedEtag) {
        if (ifNoneMatchHeader == null || ifNoneMatchHeader.isBlank()) {
            return false;
        }
        String currentUnquoted = stripWeakAndQuotes(currentQuotedEtag);
        return Arrays.stream(ifNoneMatchHeader.split(","))
                .map(String::trim)
                .filter(token -> !token.isEmpty())
                .anyMatch(token -> "*".equals(token) || Objects.equals(stripWeakAndQuotes(token), currentUnquoted));
    }

    private static String stripWeakAndQuotes(String value) {
        String trimmed = value.trim();
        if (trimmed.startsWith("W/") || trimmed.startsWith("w/")) {
            trimmed = trimmed.substring(2).trim();
        }
        if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed;
    }

    public static String sanitizeFilenameSlug(String rawTitle, String fallbackId) {
        String candidate = (rawTitle == null || rawTitle.isBlank()) ? fallbackId : rawTitle;
        String cleaned = candidate
                .replaceAll("[\\p{Cntrl}/\\\\\"'<>:;,&?%]", " ")
                .trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9._-]+", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-|-$", "");
        if (cleaned.isEmpty()) {
            cleaned = fallbackId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        }
        return cleaned.length() > 80 ? cleaned.substring(0, 80) : cleaned;
    }

    private long extractRevision(Object document) {
        for (String methodName : new String[]{"getVersion", "getRevision"}) {
            try {
                Object val = document.getClass().getMethod(methodName).invoke(document);
                if (val instanceof Number n) {
                    return n.longValue();
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return 0L;
    }

    private String extractTitle(Object document, String fallbackId) {
        try {
            Object val = document.getClass().getMethod("getTitle").invoke(document);
            if (val != null && !val.toString().isBlank()) {
                return val.toString();
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return fallbackId;
    }

    public static String contentDispositionAttachment(String filename) {
        String safe = filename.replace("\"", "").replaceAll("[\\r\\n]", "");
        return "attachment; filename=\"" + safe + "\"";
    }

    public static String cacheControlHeader() {
        return "private, must-revalidate";
    }

    public static String varyHeader() {
        return HttpHeaders.AUTHORIZATION + ", Accept-Encoding";
    }
}
