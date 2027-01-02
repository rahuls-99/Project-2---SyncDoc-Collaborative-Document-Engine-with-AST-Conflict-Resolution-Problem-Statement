package com.syncdoc.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.syncdoc.backend.service.AstTreeService.AstNode;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class AstHtmlCompilerService {

    private final ObjectMapper objectMapper;

    public AstHtmlCompilerService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String compileToHtml(String documentId, List<AstNode> roots) {
        return compileToHtml(documentId, documentId, roots);
    }

    public String compileToHtml(String documentId, String documentTitle, List<AstNode> roots) {
        int estimatedCapacity = Math.max(4096, roots.size() * 256);
        StringBuilder sb = new StringBuilder(estimatedCapacity);

        String heading = (documentTitle == null || documentTitle.isBlank()) ? documentId : documentTitle;

        sb.append("<!DOCTYPE html><html><head><meta charset=\"UTF-8\"/>")
                .append("<style>")
                .append("body{font-family:Arial,sans-serif;font-size:11pt;line-height:1.45;color:#111;margin:24px;}")
                .append("h1,h2,h3{margin:14px 0 6px;page-break-after:avoid;}")
                .append("p{margin:0 0 8px;}")
                .append("ul{margin:0 0 8px 20px;padding:0;}")
                .append("pre{background:#f4f4f5;padding:10px;font-family:monospace;font-size:9.5pt;white-space:pre-wrap;}")
                .append("</style></head><body>")
                .append("<h1>").append(escapeHtml(heading)).append("</h1>");

        for (AstNode root : roots) {
            appendNode(sb, root, 0);
        }

        sb.append("</body></html>");
        return sb.toString();
    }

    public String buildFallbackHtmlFromContent(String title, String contentJson) {
        String safeTitle = (title == null || title.isBlank()) ? "SyncDoc Export" : title;
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><head><meta charset=\"UTF-8\"/></head><body><h1>")
                .append(escapeHtml(safeTitle))
                .append("</h1>");

        if (contentJson != null && !contentJson.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(contentJson);
                JsonNode children = root.path("children");
                if (children.isArray()) {
                    for (JsonNode child : children) {
                        String type = child.path("type").asText("paragraph");
                        String text = child.path("text").asText("");
                        if (text.isBlank()) {
                            continue;
                        }

                        switch (type.toLowerCase()) {
                            case "heading", "h1" -> sb.append("<h1>").append(escapeHtml(text)).append("</h1>");
                            case "h2" -> sb.append("<h2>").append(escapeHtml(text)).append("</h2>");
                            case "h3" -> sb.append("<h3>").append(escapeHtml(text)).append("</h3>");
                            case "code" -> sb.append("<pre>").append(escapeHtml(text)).append("</pre>");
                            default -> sb.append("<p>").append(escapeHtml(text)).append("</p>");
                        }
                    }
                }
            } catch (Exception ignored) {
                // Keep heading-only fallback if JSON is malformed
            }
        }

        sb.append("</body></html>");
        return sb.toString();
    }

    private void appendNode(StringBuilder sb, AstNode node, int depth) {
        if (depth > 16) {
            return;
        }

        String type = node.block().getBlockType();
        String text = extractText(node.block().getContentJson());
        String safeText = escapeHtml(text);

        switch (type == null ? "paragraph" : type.toLowerCase()) {
            case "heading", "h1" -> sb.append("<h1>").append(safeText).append("</h1>");
            case "h2" -> sb.append("<h2>").append(safeText).append("</h2>");
            case "h3" -> sb.append("<h3>").append(safeText).append("</h3>");
            case "code" -> sb.append("<pre>").append(safeText).append("</pre>");
            case "list_item", "bullet" -> sb.append("<ul><li>").append(safeText).append("</li></ul>");
            default -> sb.append("<p>").append(safeText).append("</p>");
        }

        for (AstNode child : node.children()) {
            appendNode(sb, child, depth + 1);
        }
    }

    private String extractText(String contentJson) {
        if (contentJson == null || contentJson.isBlank()) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(contentJson);
            if (root.has("text")) {
                return root.get("text").asText("");
            }
            return contentJson;
        } catch (Exception ex) {
            return contentJson;
        }
    }

    private static String escapeHtml(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
