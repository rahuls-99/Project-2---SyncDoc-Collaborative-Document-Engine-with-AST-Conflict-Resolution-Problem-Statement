package com.syncdoc.backend.service;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.syncdoc.backend.config.PdfExportProperties;
import com.syncdoc.backend.exception.PdfExportException;
import jakarta.annotation.PreDestroy;
import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

@Service
public class PdfExportService {

    private final HtmlToXhtmlNormalizer normalizer;
    private final PdfExportProperties properties;
    private final ExecutorService renderExecutor = Executors.newFixedThreadPool(4);

    public PdfExportService(HtmlToXhtmlNormalizer normalizer, PdfExportProperties properties) {
        this.normalizer = normalizer;
        this.properties = properties;
    }

    public byte[] renderPdfBytes(String documentTitle, String sanitizedHtml) {
        String xhtml = normalizer.toStyledXhtml(documentTitle, sanitizedHtml, properties.maxHtmlBytes());

        Future<byte[]> future = renderExecutor.submit(() -> {
            try (ByteArrayOutputStream out = new ByteArrayOutputStream(16_384)) {
                Document pdfDoc = new Document(PageSize.A4, 42, 42, 48, 48);
                PdfWriter.getInstance(pdfDoc, out);
                pdfDoc.open();

                Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, new Color(15, 23, 42));
                Font h1Font = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, new Color(15, 23, 42));
                Font h2Font = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, new Color(30, 41, 59));
                Font bodyFont = FontFactory.getFont(FontFactory.HELVETICA, 10.5f, new Color(15, 23, 42));
                Font quoteFont = FontFactory.getFont(FontFactory.HELVETICA_OBLIQUE, 10.5f, new Color(51, 65, 85));
                Font codeFont = FontFactory.getFont(FontFactory.COURIER, 9.5f, new Color(15, 23, 42));

                Paragraph title = new Paragraph(
                        (documentTitle == null || documentTitle.isBlank()) ? "SyncDoc Export" : documentTitle,
                        titleFont
                );
                title.setSpacingAfter(12f);
                pdfDoc.add(title);

                org.w3c.dom.Document dom = parseXhtml(xhtml);
                NodeList bodies = dom.getElementsByTagName("body");
                if (bodies.getLength() > 0) {
                    Node body = bodies.item(0);
                    NodeList children = body.getChildNodes();
                    for (int i = 0; i < children.getLength(); i++) {
                        Node node = children.item(i);
                        if (node.getNodeType() != Node.ELEMENT_NODE) {
                            String text = node.getTextContent();
                            if (text != null && !text.isBlank()) {
                                Paragraph p = new Paragraph(text.trim(), bodyFont);
                                p.setSpacingAfter(6f);
                                pdfDoc.add(p);
                            }
                            continue;
                        }

                        String tag = node.getNodeName().toLowerCase();
                        String text = node.getTextContent() == null ? "" : node.getTextContent().trim();

                        if ("table".equals(tag)) {
                            pdfDoc.add(buildTable(node, bodyFont));
                        } else if ("ul".equals(tag) || "ol".equals(tag)) {
                            addListItems(pdfDoc, node, "ol".equals(tag), 0, bodyFont);
                        } else if ("blockquote".equals(tag)) {
                            Paragraph p = new Paragraph(text, quoteFont);
                            p.setIndentationLeft(14f);
                            p.setSpacingBefore(4f);
                            p.setSpacingAfter(8f);
                            pdfDoc.add(p);
                        } else if ("pre".equals(tag) || "code".equals(tag)) {
                            Paragraph p = new Paragraph(text, codeFont);
                            p.setSpacingBefore(4f);
                            p.setSpacingAfter(8f);
                            pdfDoc.add(p);
                        } else if ("h1".equals(tag)) {
                            Paragraph p = new Paragraph(text, h1Font);
                            p.setSpacingBefore(10f);
                            p.setSpacingAfter(4f);
                            pdfDoc.add(p);
                        } else if ("h2".equals(tag) || "h3".equals(tag)) {
                            Paragraph p = new Paragraph(text, h2Font);
                            p.setSpacingBefore(8f);
                            p.setSpacingAfter(3f);
                            pdfDoc.add(p);
                        } else if (!text.isBlank()) {
                            Paragraph p = new Paragraph(text, bodyFont);
                            p.setSpacingAfter(6f);
                            pdfDoc.add(p);
                        }
                    }
                }

                pdfDoc.close();

                byte[] pdfBytes = out.toByteArray();
                if (pdfBytes.length == 0) {
                    throw new PdfExportException(HttpStatus.UNPROCESSABLE_ENTITY, "EMPTY_PDF", "PDF output was empty");
                }
                if (pdfBytes.length > properties.maxPdfBytes()) {
                    throw new PdfExportException(
                            HttpStatus.PAYLOAD_TOO_LARGE,
                            "PDF_TOO_LARGE",
                            "Generated PDF exceeds maximum allowed size"
                    );
                }
                return pdfBytes;
            } catch (PdfExportException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new PdfExportException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "PDF_RENDER_FAILED",
                        "Failed to render sanitized HTML into PDF",
                        ex
                );
            }
        });

        try {
            return future.get(properties.renderTimeoutMs(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new PdfExportException(
                    HttpStatus.REQUEST_TIMEOUT,
                    "PDF_RENDER_TIMEOUT",
                    "PDF rendering exceeded configured timeout",
                    ex
            );
        } catch (Exception ex) {
            if (ex.getCause() instanceof PdfExportException pdfEx) {
                throw pdfEx;
            }
            throw new PdfExportException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "PDF_EXPORT_ERROR",
                    "Unexpected error during PDF export",
                    ex
            );
        }
    }

    private void addListItems(Document pdfDoc, Node listNode, boolean ordered, int depth, Font font) throws Exception {
        NodeList children = listNode.getChildNodes();
        int index = 1;
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) continue;
            String tag = child.getNodeName().toLowerCase();
            if ("li".equals(tag)) {
                String prefix = ordered ? (index + ". ") : "• ";
                String itemText = extractDirectListItemText(child);
                if (!itemText.isBlank()) {
                    Paragraph p = new Paragraph(prefix + itemText, font);
                    p.setIndentationLeft(16f + (depth * 14f));
                    p.setSpacingAfter(4f);
                    pdfDoc.add(p);
                }
                NodeList nested = child.getChildNodes();
                for (int j = 0; j < nested.getLength(); j++) {
                    Node sub = nested.item(j);
                    if (sub.getNodeType() == Node.ELEMENT_NODE) {
                        String subTag = sub.getNodeName().toLowerCase();
                        if ("ul".equals(subTag) || "ol".equals(subTag)) {
                            addListItems(pdfDoc, sub, "ol".equals(subTag), depth + 1, font);
                        }
                    }
                }
                index++;
            } else if ("ul".equals(tag) || "ol".equals(tag)) {
                addListItems(pdfDoc, child, "ol".equals(tag), depth + 1, font);
            }
        }
    }

    private String extractDirectListItemText(Node liNode) {
        StringBuilder sb = new StringBuilder();
        NodeList children = liNode.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                String tag = child.getNodeName().toLowerCase();
                if ("ul".equals(tag) || "ol".equals(tag)) continue;
            }
            String t = child.getTextContent();
            if (t != null) sb.append(t);
        }
        return sb.toString().trim();
    }

    private org.w3c.dom.Document parseXhtml(String xhtml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);

        DocumentBuilder builder = factory.newDocumentBuilder();
        builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));

        try (ByteArrayInputStream in = new ByteArrayInputStream(xhtml.getBytes(StandardCharsets.UTF_8))) {
            return builder.parse(in);
        }
    }

    private PdfPTable buildTable(Node tableNode, Font cellFont) {
        List<List<String>> rows = new ArrayList<>();
        int maxCols = 1;
        collectRows(tableNode, rows);
        for (List<String> row : rows) {
            if (row.size() > maxCols) maxCols = row.size();
        }

        PdfPTable table = new PdfPTable(maxCols);
        table.setWidthPercentage(100f);
        table.setSpacingBefore(6f);
        table.setSpacingAfter(10f);

        for (List<String> row : rows) {
            for (int c = 0; c < maxCols; c++) {
                String value = c < row.size() ? row.get(c) : "";
                PdfPCell pdfCell = new PdfPCell(new Phrase(value, cellFont));
                pdfCell.setPadding(5f);
                pdfCell.setHorizontalAlignment(Element.ALIGN_LEFT);
                table.addCell(pdfCell);
            }
        }
        return table;
    }

    private void collectRows(Node node, List<List<String>> rows) {
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) continue;
            String name = child.getNodeName().toLowerCase();
            if ("tr".equals(name)) {
                List<String> cells = new ArrayList<>();
                NodeList cellNodes = child.getChildNodes();
                for (int j = 0; j < cellNodes.getLength(); j++) {
                    Node cell = cellNodes.item(j);
                    if (cell.getNodeType() == Node.ELEMENT_NODE) {
                        String cellTag = cell.getNodeName().toLowerCase();
                        if ("th".equals(cellTag) || "td".equals(cellTag)) {
                            cells.add(cell.getTextContent() == null ? "" : cell.getTextContent().trim());
                        }
                    }
                }
                if (!cells.isEmpty()) rows.add(cells);
            } else {
                collectRows(child, rows);
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        renderExecutor.shutdownNow();
    }
}
