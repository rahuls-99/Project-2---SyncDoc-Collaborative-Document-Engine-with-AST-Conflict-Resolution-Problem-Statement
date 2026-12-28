package com.syncdoc.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "syncdoc.export.pdf")
public record PdfExportProperties(
        int maxHtmlBytes,
        int maxPdfBytes,
        long renderTimeoutMs,
        boolean attachment,
        String cacheControl
) {
    public PdfExportProperties {
        if (maxHtmlBytes <= 0) maxHtmlBytes = 1_048_576;
        if (maxPdfBytes <= 0) maxPdfBytes = 10_485_760;
        if (renderTimeoutMs <= 0) renderTimeoutMs = 10_000L;
        if (cacheControl == null || cacheControl.isBlank()) {
            cacheControl = "private, max-age=60, must-revalidate";
        }
    }
}
