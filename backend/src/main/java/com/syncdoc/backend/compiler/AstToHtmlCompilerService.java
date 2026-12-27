package com.syncdoc.backend.compiler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

@Service
public class AstToHtmlCompilerService {

    private static final Logger log = LoggerFactory.getLogger(AstToHtmlCompilerService.class);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HtmlSanitizerService sanitizerService;

    public AstToHtmlCompilerService(HtmlSanitizerService sanitizerService) {
        this.sanitizerService = sanitizerService;
    }

    public AstCompileResult compile(String docId, long revision, String astJson) {
        JsonNode root = parseAst(astJson);
        StringBuilder out = new StringBuilder();
        out.append("<article class=\"syncdoc-document\">");

        JsonNode blocks = extractBlocks(root);
        if (blocks != null && blocks.isArray() && blocks.size() > 0) {
            for (JsonNode block : blocks) {
                renderBlock(block, out);
            }
        } else {
            out.append("<p class=\"syncdoc-empty\"><br/></p>");
        }

        out.append("</article>");

        String sanitized = sanitizerService.sanitize(out.toString());
        String etag = sha256Hex(docId + ":" + revision + ":" + sanitized);
        return new AstCompileResult(docId, revision, sanitized, etag);
    }

    private JsonNode parseAst(String astJson) {
        if (astJson == null || astJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(astJson);
        } catch (Exception ex) {
            throw new AstValidationException("Invalid AST JSON payload", ex);
        }
    }

    private JsonNode extractBlocks(JsonNode root) {
        if (root == null || root.isMissingNode() || root.isNull()) {
            return null;
        }
        if (root.isArray()) {
            return root;
        }
        if (root.has("blocks") && root.get("blocks").isArray()) {
            return root.get("blocks");
        }
        if (root.has("children") && root.get("children").isArray()) {
            return root.get("children");
        }
        return null;
    }

    private void renderBlock(JsonNode block, StringBuilder out) {
        if (block == null || !block.isObject()) {
            return;
        }

        String blockId = textOrDefault(block, "id", textOrDefault(block, "blockId", "blk"));
        String safeBlockId = escapeAttr(blockId);
        String type = textOrDefault(block, "type", "paragraph").trim().toLowerCase();

        switch (type) {
            case "heading" -> renderHeading(block, safeBlockId, out);
            case "paragraph" -> renderParagraph(block, safeBlockId, out);
            case "code", "code_block" -> renderCodeBlock(block, safeBlockId, out);
            case "list", "bullet_list", "ordered_list" -> renderList(block, type, safeBlockId, out);
            default -> renderFallbackBlock(block, type, safeBlockId, out);
        }
    }

    private void renderHeading(JsonNode block, String safeBlockId, StringBuilder out) {
        int rawLevel = block.path("attrs").path("level").asInt(block.path("level").asInt(2));
        int level = Math.max(1, Math.min(6, rawLevel));
        String tag = "h" + level;

        out.append('<').append(tag)
                .append(" data-block-id=\"").append(safeBlockId).append("\">");
        String content = renderInlineContainer(block, out);
        if (content.isBlank()) {
            out.append("<br/>");
        }
        out.append("</").append(tag).append('>');
    }

    private void renderParagraph(JsonNode block, String safeBlockId, StringBuilder out) {
        out.append("<p data-block-id=\"").append(safeBlockId).append("\">");
        int beforeLen = out.length();
        renderInlineContainer(block, out);
        if (out.length() == beforeLen) {
            out.append("<br/>");
        }
        out.append("</p>");
    }

    private void renderCodeBlock(JsonNode block, String safeBlockId, StringBuilder out) {
        String rawLang = block.path("attrs").path("language").asText(block.path("language").asText(""));
        String safeLang = sanitizerService.sanitizeLanguageClass(rawLang);
        String codeText = extractPlainText(block);

        out.append("<pre data-block-id=\"").append(safeBlockId).append("\">")
                .append("<code class=\"language-").append(safeLang).append("\">")
                .append(escapeHtml(codeText))
                .append("</code></pre>");
    }

    private void renderList(JsonNode block, String type, String safeBlockId, StringBuilder out) {
        boolean ordered = "ordered_list".equals(type)
                || "ordered".equalsIgnoreCase(block.path("attrs").path("kind").asText(""))
                || block.path("ordered").asBoolean(false);
        String listTag = ordered ? "ol" : "ul";

        out.append('<').append(listTag)
                .append(" data-block-id=\"").append(safeBlockId).append("\">");

        JsonNode items = block.has("items") && block.get("items").isArray()
                ? block.get("items")
                : block.path("children");

        if (items.isArray()) {
            for (JsonNode item : items) {
                renderListItem(item, out);
            }
        }

        out.append("</").append(listTag).append('>');
    }

    private void renderListItem(JsonNode item, StringBuilder out) {
        if (item == null || item.isNull()) {
            return;
        }
        String itemId = escapeAttr(textOrDefault(item, "id", textOrDefault(item, "blockId", "li")));
        out.append("<li data-block-id=\"").append(itemId).append("\">");

        if (item.isTextual()) {
            out.append(escapeHtml(item.asText()));
            out.append("</li>");
            return;
        }

        JsonNode children = item.has("children") && item.get("children").isArray()
                ? item.get("children")
                : item.path("content");

        if (children.isArray() && children.size() > 0) {
            for (JsonNode child : children) {
                String childType = child.path("type").asText("");
                if ("list".equals(childType) || "bullet_list".equals(childType) || "ordered_list".equals(childType)) {
                    renderBlock(child, out);
                } else if (child.isObject() && child.has("type")) {
                    renderInlineNode(child, out);
                } else {
                    renderBlock(child, out);
                }
            }
        } else {
            out.append(escapeHtml(extractPlainText(item)));
        }

        out.append("</li>");
    }

    private void renderFallbackBlock(JsonNode block, String type, String safeBlockId, StringBuilder out) {
        log.warn("Unsupported AST block type '{}' for blockId '{}'; falling back to paragraph", type, safeBlockId);
        out.append("<p data-block-id=\"").append(safeBlockId)
                .append("\" data-block-type=\"").append(escapeAttr(type)).append("\">");
        int beforeLen = out.length();
        renderInlineContainer(block, out);
        if (out.length() == beforeLen) {
            out.append("<br/>");
        }
        out.append("</p>");
    }

    private String renderInlineContainer(JsonNode block, StringBuilder out) {
        int start = out.length();
        JsonNode content = block.has("content") && block.get("content").isArray()
                ? block.get("content")
                : block.path("children");

        if (content.isArray() && content.size() > 0) {
            for (JsonNode node : content) {
                renderInlineNode(node, out);
            }
        } else if (block.has("text") && block.get("text").isTextual()) {
            out.append(escapeHtml(block.get("text").asText()));
        }
        return out.substring(start);
    }

    private void renderInlineNode(JsonNode node, StringBuilder out) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isTextual()) {
            out.append(escapeHtml(node.asText()));
            return;
        }

        String text = node.path("text").asText("");
        String escaped = escapeHtml(text);

        JsonNode marks = node.get("marks");
        boolean bold = false;
        boolean italic = false;
        boolean strike = false;
        boolean code = false;

        if (marks != null && marks.isArray()) {
            for (JsonNode mark : marks) {
                String markType = mark.isTextual() ? mark.asText() : mark.path("type").asText("");
                switch (markType.toLowerCase()) {
                    case "bold", "strong" -> bold = true;
                    case "italic", "em" -> italic = true;
                    case "strike", "s" -> strike = true;
                    case "code" -> code = true;
                    default -> {
                    }
                }
            }
        } else if (marks != null && marks.isObject()) {
            for (Map.Entry<String, JsonNode> entry : marks.properties()) {
                if (entry.getValue().asBoolean(false)) {
                    switch (entry.getKey().toLowerCase()) {
                        case "bold", "strong" -> bold = true;
                        case "italic", "em" -> italic = true;
                        case "strike", "s" -> strike = true;
                        case "code" -> code = true;
                        default -> {
                        }
                    }
                }
            }
        }

        if (code) out.append("<code>");
        if (strike) out.append("<s>");
        if (italic) out.append("<em>");
        if (bold) out.append("<strong>");
        out.append(escaped);
        if (bold) out.append("</strong>");
        if (italic) out.append("</em>");
        if (strike) out.append("</s>");
        if (code) out.append("</code>");
    }

    private String extractPlainText(JsonNode node) {
        if (node == null || node.isNull()) {
            return "";
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.has("text") && node.get("text").isTextual()) {
            return node.get("text").asText();
        }
        StringBuilder sb = new StringBuilder();
        JsonNode children = node.has("content") ? node.get("content") : node.path("children");
        if (children.isArray()) {
            for (JsonNode child : children) {
                sb.append(extractPlainText(child));
            }
        }
        return sb.toString();
    }

    private String textOrDefault(JsonNode node, String field, String fallback) {
        JsonNode v = node.get(field);
        return (v != null && v.isTextual() && !v.asText().isBlank()) ? v.asText() : fallback;
    }

    private String escapeAttr(String value) {
        return escapeHtml(value);
    }

    private String escapeHtml(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
