package com.syncdoc.backend.service;

import com.lowagie.text.Document;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import com.syncdoc.backend.service.AstTreeService.AstNode;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class DocumentExportService {

    private static final Logger log = LoggerFactory.getLogger(DocumentExportService.class);

    private final AstTreeService astTreeService;
    private final AstHtmlCompilerService htmlCompilerService;

    public DocumentExportService(
            AstTreeService astTreeService,
            AstHtmlCompilerService htmlCompilerService
    ) {
        this.astTreeService = astTreeService;
        this.htmlCompilerService = htmlCompilerService;
    }

    public String exportHtml(String documentId) {
        long startNs = System.nanoTime();
        List<AstNode> roots = astTreeService.loadTree(documentId);
        String html = htmlCompilerService.compileToHtml(documentId, roots);
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000;
        log.info("HTML export completed: docId={}, rootNodes={}, elapsedMs={}", documentId, roots.size(), elapsedMs);
        return html;
    }

    public void streamPdf(String documentId, OutputStream outputStream) throws Exception {
        long startNs = System.nanoTime();
        List<AstNode> roots = astTreeService.loadTree(documentId);
        String html = htmlCompilerService.compileToHtml(documentId, roots);

        Document document = new Document(PageSize.A4, 36, 36, 36, 36);
        PdfWriter writer = PdfWriter.getInstance(document, outputStream);
        writer.setFullCompression();
        document.open();

        String plainFallback = html.replaceAll("<[^>]+>", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();

        for (String line : plainFallback.split("\n")) {
            if (!line.isBlank()) {
                document.add(new Paragraph(line));
            }
        }

        document.close();
        outputStream.flush();

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000;
        int approxBytes = html.getBytes(StandardCharsets.UTF_8).length;
        log.info(
                "PDF export streamed: docId={}, rootNodes={}, htmlBytes={}, elapsedMs={}",
                documentId,
                roots.size(),
                approxBytes,
                elapsedMs
        );
    }
}
