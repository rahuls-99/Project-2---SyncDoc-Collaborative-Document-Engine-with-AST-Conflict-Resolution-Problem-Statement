package com.syncdoc.backend.service;

import com.syncdoc.backend.service.AstTreeService.AstNode;
import java.io.OutputStream;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class DocumentExportService {

    private static final Logger log = LoggerFactory.getLogger(DocumentExportService.class);

    private final AstTreeService astTreeService;
    private final AstHtmlCompilerService htmlCompilerService;
    private final PdfExportService pdfExportService;

    public DocumentExportService(
            AstTreeService astTreeService,
            AstHtmlCompilerService htmlCompilerService,
            PdfExportService pdfExportService
    ) {
        this.astTreeService = astTreeService;
        this.htmlCompilerService = htmlCompilerService;
        this.pdfExportService = pdfExportService;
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

        byte[] pdfBytes = pdfExportService.renderPdfBytes(documentId, html);
        outputStream.write(pdfBytes);
        outputStream.flush();

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000;
        log.info(
                "PDF export streamed: docId={}, rootNodes={}, pdfBytes={}, elapsedMs={}",
                documentId,
                roots.size(),
                pdfBytes.length,
                elapsedMs
        );
    }
}
