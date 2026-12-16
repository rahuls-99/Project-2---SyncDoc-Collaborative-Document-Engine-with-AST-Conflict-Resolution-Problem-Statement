package com.syncdoc.backend.validation;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.Set;

@Component
public class AstValidator {

    private static final JsonMapper JSON_MAPPER = JsonMapper.shared();
    private static final int MAX_DEPTH = 30;

    private static final Set<String> ALLOWED_BLOCK_TYPES = Set.of(
            "doc",
            "paragraph",
            "heading",
            "list",
            "list_item",
            "code_block",
            "quote"
    );

    public void validateContent(String content) {
        if (content == null || content.isBlank()) {
            return;
        }

        JsonNode root;
        try {
            root = JSON_MAPPER.readTree(content);
        } catch (Exception ex) {
            throw new AstValidationException("Invalid AST JSON format: " + ex.getMessage());
        }

        if (root == null || !root.isObject()) {
            throw new AstValidationException("AST root must be a JSON object");
        }

        Set<String> visiting = new HashSet<>();
        Set<String> visited = new HashSet<>();

        validateNode(root, 0, visiting, visited);
    }

    private void validateNode(JsonNode node, int depth, Set<String> visiting, Set<String> visited) {
        if (depth > MAX_DEPTH) {
            throw new AstValidationException("AST nesting depth exceeds maximum allowed limit (" + MAX_DEPTH + ")");
        }

        if (node == null || !node.isObject()) {
            throw new AstValidationException("Each AST node must be a JSON object");
        }

        JsonNode typeNode = node.get("type");
        if (typeNode == null || !typeNode.isString() || typeNode.asString().isBlank()) {
            throw new AstValidationException("AST node is missing valid 'type'");
        }

        String blockType = typeNode.asString().trim();
        if (!ALLOWED_BLOCK_TYPES.contains(blockType)) {
            throw new AstValidationException("Invalid AST block type: " + blockType);
        }

        JsonNode idNode = node.get("id");
        String nodeId = (idNode != null && idNode.isString() && !idNode.asString().isBlank())
                ? idNode.asString().trim()
                : null;

        if (nodeId != null) {
            if (visiting.contains(nodeId)) {
                throw new AstValidationException("Circular reference detected in AST at node id: " + nodeId);
            }
            visiting.add(nodeId);
        }

        try {
            JsonNode childrenNode = node.get("children");
            if (childrenNode != null && !childrenNode.isNull()) {
                if (!childrenNode.isArray()) {
                    throw new AstValidationException("'children' field must be an array");
                }
                for (JsonNode child : childrenNode) {
                    validateNode(child, depth + 1, visiting, visited);
                }
            }
        } finally {
            if (nodeId != null) {
                visiting.remove(nodeId);
                visited.add(nodeId);
            }
        }
    }
}
