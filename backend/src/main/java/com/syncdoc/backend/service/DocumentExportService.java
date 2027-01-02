package com.syncdoc.backend.service;

import com.syncdoc.backend.model.Document;
import com.syncdoc.backend.repository.DocumentRepository;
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
    private final DocumentRepository documentRepository;

    public DocumentExportService(
            AstTreeService astTreeService,
            AstHtmlCompilerService htmlCompilerService,
            PdfExportService pdfExportService,
            DocumentRepository documentRepository
    ) {
        this.astTreeService = astTreeService;
        this.htmlCompilerService = htmlCompilerService;
        this.pdfExportService = pdfExportService;
        this.documentRepository = documentRepository;
    }

    public String exportHtml(String documentId) {
        long startNs = System.nanoTime();
        Document doc = documentRepository.findByDocId(documentId).orElse(null);
        String title = resolveTitle(documentId, doc);

        List<AstNode> roots = astTreeService.loadTree(documentId);
        String html = buildHtml(documentId, title, doc, roots);

        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000;
        log.info("HTML export completed: docId={}, rootNodes={}, elapsedMs={}", documentId, roots.size(), elapsedMs);
        return html;
    }

    public void streamPdf(String documentId, OutputStream outputStream) throws Exception {
        long startNs = System.nanoTime();
        Document doc = documentRepository.findByDocId(documentId).orElse(null);
        String title = resolveTitle(documentId, doc);

        List<AstNode> roots = astTreeService.loadTree(documentId);
        String html = buildHtml(documentId, title, doc, roots);

        byte[] pdfBytes = pdfExportService.renderPdfBytes(title, html);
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

    private String buildHtml(String documentId, String title, Document doc, List<AstNode> roots) {
        if (roots != null && !roots.isEmpty()) {
            return htmlCompilerService.compileToHtml(documentId, title, roots);
        }
        if (doc != null && doc.getContent() != null && !doc.getContent().isBlank()) {
            return htmlCompilerService.buildFallbackHtmlFromContent(title, doc.getContent());
        }
        return htmlCompilerService.compileToHtml(documentId, title, List.of());
    }

    private String resolveTitle(String documentId, Document doc) {
        if (doc != null && doc.getTitle() != null && !doc.getTitle().isBlank()) {
            return doc.getTitle();
        }
        return documentId;
    }
}
