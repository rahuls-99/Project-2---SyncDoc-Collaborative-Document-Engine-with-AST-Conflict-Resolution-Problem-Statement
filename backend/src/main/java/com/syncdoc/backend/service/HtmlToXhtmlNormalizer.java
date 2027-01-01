package com.syncdoc.backend.service;
import com.syncdoc.backend.exception.PdfExportException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
@Component
public class HtmlToXhtmlNormalizer {
    private static final Pattern VOID_TAG_PATTERN =
            Pattern.compile("<(br|hr|img|meta|link|input)(\\b[^>]*)?(?<!/)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_AMPERSAND =
            Pattern.compile("&(?!(?:amp|lt|gt|quot|apos|#\\d+|#x[0-9a-fA-F]+);)");
    private static final Pattern BODY_PATTERN =
            Pattern.compile("(?is)<body[^>]*>(.*)</body>");
    private static final String PRINT_CSS = """
            @page {
              size: A4;
              margin: 18mm 16mm 18mm 16mm;
              @bottom-right {
                content: "Page " counter(page) " of " counter(pages);
                font-size: 9pt;
                color: #64748b;
              }
            }
            body {
              font-family: "DejaVu Sans", "Noto Sans", Arial, sans-serif;
              font-size: 10.5pt;
              line-height: 1.55;
              color: #0f172a;
              margin: 0;
            }
            h1, h2, h3 {
              color: #0f172a;
              page-break-after: avoid;
              break-after: avoid;
            }
            pre, code {
              font-family: "DejaVu Sans Mono", Consolas, monospace;
              background: #f1f5f9;
              border-radius: 4px;
            }
            pre {
              padding: 10px 12px;
              white-space: pre-wrap;
              word-break: break-word;
            }
            table {
              width: 100%;
              border-collapse: collapse;
              margin: 12px 0;
            }
            th, td {
              border: 1px solid #cbd5e1;
              padding: 6px 8px;
              text-align: left;
            }
            blockquote {
              border-left: 3px solid #2563eb;
              margin: 12px 0;
              padding: 4px 12px;
              color: #334155;
            }
            """;
    public String toStyledXhtml(String documentTitle, String sanitizedHtml, int maxHtmlBytes) {
        if (sanitizedHtml == null || sanitizedHtml.isBlank()) {
            throw new PdfExportException(HttpStatus.UNPROCESSABLE_ENTITY, "EMPTY_HTML", "Compiled HTML is empty");
        }
        byte[] raw = sanitizedHtml.getBytes(StandardCharsets.UTF_8);
        if (raw.length > maxHtmlBytes) {
            throw new PdfExportException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "HTML_TOO_LARGE",
                    "Sanitized HTML exceeds maximum allowed size for PDF export"
            );
        }
        String inner = sanitizedHtml
                .replaceFirst("(?is)^\\s*<\\?xml[^>]*\\?>\\s*", "")
                .replaceFirst("(?is)^\\s*<!DOCTYPE[^>]*>\\s*", "")
                .replaceFirst("(?is)^\\s*<html[^>]*>\\s*", "")
                .replaceFirst("(?is)\\s*</html>\\s*$", "")
                .replaceFirst("(?is)^\\s*<head>.*?</head>\\s*", "");
        Matcher bodyMatch = BODY_PATTERN.matcher(inner);
        String bodySource = bodyMatch.find() ? bodyMatch.group(1) : inner;
        String normalized = BARE_AMPERSAND.matcher(bodySource).replaceAll("&amp;");
        String xhtmlBody = VOID_TAG_PATTERN.matcher(normalized).replaceAll("<$1$2 />");
        String safeTitle = escapeText(documentTitle == null || documentTitle.isBlank() ? "SyncDoc Export" : documentTitle);
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml">
                  <head>
                    <meta charset="UTF-8" />
                    <title>%s</title>
                    <style type="text/css">%s</style>
                  </head>
                  <body>%s</body>
                </html>
                """.formatted(safeTitle, PRINT_CSS, xhtmlBody);
    }
    private String escapeText(String input) {
        return input
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}