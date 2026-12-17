package com.syncdoc.backend.validation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AstValidatorTest {

    private AstValidator validator;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        validator = new AstValidator();
        objectMapper = new ObjectMapper();
    }

    @Test
    void validAstWithAllAllowedTypesAndNestedChildrenPasses() {
        String validAst = """
                {
                  "id": "root",
                  "type": "doc",
                  "children": [
                    {
                      "id": "h1",
                      "type": "heading",
                      "level": 1,
                      "text": "Day 6 Guide",
                      "children": []
                    },
                    {
                      "id": "p1",
                      "type": "paragraph",
                      "text": "Overview paragraph",
                      "children": []
                    },
                    {
                      "id": "list1",
                      "type": "list",
                      "children": [
                        {
                          "id": "li1",
                          "type": "list_item",
                          "text": "First item",
                          "children": [
                            {
                              "id": "q1",
                              "type": "quote",
                              "text": "Nested quote",
                              "children": []
                            }
                          ]
                        }
                      ]
                    },
                    {
                      "id": "code1",
                      "type": "code_block",
                      "language": "java",
                      "text": "System.out.println(\\"ok\\");",
                      "children": []
                    }
                  ]
                }
                """;

        assertDoesNotThrow(() -> validator.validateContent(validAst));
    }

    @Test
    void invalidBlockTypeThrowsAstValidationException() {
        String invalidTypeAst = """
                {
                  "id": "root",
                  "type": "doc",
                  "children": [
                    {
                      "id": "w1",
                      "type": "unsupported_widget",
                      "text": "Bad block",
                      "children": []
                    }
                  ]
                }
                """;

        AstValidationException ex = assertThrows(
                AstValidationException.class,
                () -> validator.validateContent(invalidTypeAst)
        );
        assertTrue(ex.getMessage().toLowerCase().contains("type"));
    }

    @Test
    void missingOrBlankTypeThrowsAstValidationException() {
        String missingTypeAst = """
                {
                  "id": "root",
                  "type": "doc",
                  "children": [
                    {
                      "id": "b1",
                      "text": "No type field",
                      "children": []
                    }
                  ]
                }
                """;

        String blankTypeAst = """
                {
                  "id": "root",
                  "type": "doc",
                  "children": [
                    {
                      "id": "b2",
                      "type": "   ",
                      "text": "Blank type field",
                      "children": []
                    }
                  ]
                }
                """;

        assertThrows(AstValidationException.class, () -> validator.validateContent(missingTypeAst));
        assertThrows(AstValidationException.class, () -> validator.validateContent(blankTypeAst));
    }

    @Test
    void nestingDepthWithinLimitPassesAndExceeding30Throws() {
        // Depth 30: root (depth 0) -> 30 nested paragraphs (depth 1..30)
        ObjectNode rootAt30 = objectMapper.createObjectNode();
        rootAt30.put("id", "root");
        rootAt30.put("type", "doc");
        ObjectNode cursor = rootAt30;
        for (int i = 1; i <= 30; i++) {
            ObjectNode child = objectMapper.createObjectNode();
            child.put("id", "n-" + i);
            child.put("type", "paragraph");
            ArrayNode arr = objectMapper.createArrayNode();
            arr.add(child);
            cursor.set("children", arr);
            cursor = child;
        }
        cursor.set("children", objectMapper.createArrayNode());

        assertDoesNotThrow(() -> validator.validateContent(objectMapper.writeValueAsString(rootAt30)));

        // Depth 31: adds one more nested paragraph -> exceeds MAX_DEPTH (30)
        ObjectNode extraChild = objectMapper.createObjectNode();
        extraChild.put("id", "n-31");
        extraChild.put("type", "paragraph");
        extraChild.set("children", objectMapper.createArrayNode());
        ArrayNode overArr = objectMapper.createArrayNode();
        overArr.add(extraChild);
        cursor.set("children", overArr);

        AstValidationException ex = assertThrows(
                AstValidationException.class,
                () -> validator.validateContent(objectMapper.writeValueAsString(rootAt30))
        );
        assertTrue(ex.getMessage().toLowerCase().contains("depth"));
    }

    @Test
    void circularReferenceInAncestryThrowsAstValidationException() {
        String cyclicAst = """
                {
                  "id": "node-a",
                  "type": "doc",
                  "children": [
                    {
                      "id": "node-b",
                      "type": "list",
                      "children": [
                        {
                          "id": "node-a",
                          "type": "list_item",
                          "children": []
                        }
                      ]
                    }
                  ]
                }
                """;

        AstValidationException ex = assertThrows(
                AstValidationException.class,
                () -> validator.validateContent(cyclicAst)
        );
        assertTrue(ex.getMessage().toLowerCase().contains("circular"));
    }

    @Test
    void nonObjectNodeOrNonArrayChildrenThrowsAstValidationException() {
        String nonObjectRoot = """
                [
                  { "id": "p1", "type": "paragraph", "children": [] }
                ]
                """;

        String nonArrayChildren = """
                {
                  "id": "root",
                  "type": "doc",
                  "children": { "id": "not-an-array", "type": "paragraph" }
                }
                """;

        assertThrows(AstValidationException.class, () -> validator.validateContent(nonObjectRoot));
        assertThrows(AstValidationException.class, () -> validator.validateContent(nonArrayChildren));
    }
}
