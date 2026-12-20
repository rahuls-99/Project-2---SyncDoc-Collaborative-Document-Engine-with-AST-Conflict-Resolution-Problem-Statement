package com.syncdoc.backend.service;

import com.syncdoc.backend.dto.AddBlockRequest;
import com.syncdoc.backend.dto.BlockMutationResponse;
import com.syncdoc.backend.dto.DeleteBlockRequest;
import com.syncdoc.backend.dto.UpdateBlockRequest;
import com.syncdoc.backend.model.Document;
import com.syncdoc.backend.repository.DocumentRepository;
import com.syncdoc.backend.repository.UserRepository;
import com.syncdoc.backend.validation.AstValidationException;
import com.syncdoc.backend.validation.AstValidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocBlockServiceOrderingTest {

    private static final String DOC_ID = "DOC-TEST-1";
    private static final String OWNER_EMAIL = "rahul@syncdoc.local";

    @Mock
    private DocumentRepository documentRepository;
    private UserRepository userRepository;

    @Mock
    private AstValidator astValidator;

    private ObjectMapper objectMapper;
    private DocBlockService docBlockService;
    private Document sampleDoc;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        docBlockService = new DocBlockService(documentRepository, userRepository, astValidator, objectMapper);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(OWNER_EMAIL, "pwd", List.of())
        );

        String initialAst = """
                {
                  "id": "root",
                  "type": "doc",
                  "children": [
                    {
                      "id": "sec-1",
                      "type": "list",
                      "children": [
                        { "id": "li-a", "type": "list_item", "text": "Item A", "children": [] },
                        { "id": "li-b", "type": "list_item", "text": "Item B", "children": [] },
                        { "id": "li-c", "type": "list_item", "text": "Item C", "children": [] }
                      ]
                    },
                    {
                      "id": "p-end",
                      "type": "paragraph",
                      "text": "Trailing paragraph",
                      "children": []
                    }
                  ]
                }
                """;

        sampleDoc = new Document();
        sampleDoc.setDocId(DOC_ID);
        sampleDoc.setOwnerUserId(OWNER_EMAIL);
        sampleDoc.setContent(initialAst);
        sampleDoc.setRevision(1L);
        sampleDoc.setUpdatedAt(LocalDateTime.now());
        ReflectionTestUtils.setField(sampleDoc, "version", 0L);

        lenient().when(documentRepository.findByDocId(DOC_ID)).thenReturn(Optional.of(sampleDoc));
        lenient().when(documentRepository.saveAndFlush(any(Document.class))).thenAnswer(invocation -> {
            Document d = invocation.getArgument(0);
            Long currentVer = (Long) ReflectionTestUtils.getField(d, "version");
            ReflectionTestUtils.setField(d, "version", (currentVer == null ? 0L : currentVer) + 1L);
            d.setUpdatedAt(LocalDateTime.now());
            return d;
        });
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void addBlockWithNestedParentAppendsAtParentEndAndPreservesSiblingOrder() throws Exception {
        JsonNode newItem = objectMapper.readTree("""
                {
                  "id": "li-d",
                  "type": "list_item",
                  "text": "Item D",
                  "children": []
                }
                """);
        AddBlockRequest request = new AddBlockRequest("sec-1", newItem, 0L);

        BlockMutationResponse res = docBlockService.addBlock(DOC_ID, request, null);

        assertEquals("li-d", res.blockId());
        assertEquals(1L, res.version());
        assertEquals(2L, res.revision());

        // Root children order remains [sec-1, p-end]
        JsonNode rootChildren = res.ast().get("children");
        assertEquals(List.of("sec-1", "p-end"), extractIds(rootChildren));

        // sec-1 children order becomes [li-a, li-b, li-c, li-d]
        JsonNode sec1Children = rootChildren.get(0).get("children");
        assertEquals(List.of("li-a", "li-b", "li-c", "li-d"), extractIds(sec1Children));
    }

    @Test
    void addBlockWithBlankParentIdDefaultsToRoot() throws Exception {
        JsonNode newParagraph = objectMapper.readTree("""
                {
                  "id": "p-root-new",
                  "type": "paragraph",
                  "text": "Added to root",
                  "children": []
                }
                """);
        AddBlockRequest request = new AddBlockRequest("  ", newParagraph, 0L);

        BlockMutationResponse res = docBlockService.addBlock(DOC_ID, request, null);

        assertEquals(List.of("sec-1", "p-end", "p-root-new"), extractIds(res.ast().get("children")));
    }

    @Test
    void updateBlockInNestedHierarchyPreservesSurroundingOrder() {
        UpdateBlockRequest request = new UpdateBlockRequest(
                "li-b",
                "list_item",
                "Item B Updated",
                null,
                null,
                null,
                0L
        );

        BlockMutationResponse res = docBlockService.updateBlock(DOC_ID, null, request, null);

        JsonNode sec1Children = res.ast().get("children").get(0).get("children");
        assertEquals(List.of("li-a", "li-b", "li-c"), extractIds(sec1Children));
        assertEquals("Item B Updated", sec1Children.get(1).get("text").asString());
    }

    @Test
    void deleteMiddleSiblingPreservesRemainingOrderAndBlocksRootDeletion() {
        DeleteBlockRequest deleteMiddle = new DeleteBlockRequest("li-b", 0L);
        BlockMutationResponse afterDelete = docBlockService.deleteBlock(DOC_ID, null, deleteMiddle, null);

        JsonNode sec1Children = afterDelete.ast().get("children").get(0).get("children");
        assertEquals(List.of("li-a", "li-c"), extractIds(sec1Children));

        // Attempt to delete root node -> AstValidationException
        DeleteBlockRequest deleteRoot = new DeleteBlockRequest("root", 1L);
        assertThrows(
                AstValidationException.class,
                () -> docBlockService.deleteBlock(DOC_ID, null, deleteRoot, null)
        );
    }

    @Test
    void staleVersionThrows409ConflictWithoutSaving() {
        UpdateBlockRequest staleRequest = new UpdateBlockRequest(
                "li-a",
                null,
                "Should fail",
                null,
                null,
                null,
                99L
        );

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> docBlockService.updateBlock(DOC_ID, null, staleRequest, null)
        );

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verify(documentRepository, never()).saveAndFlush(any());
    }

    @Test
    void astValidatorExceptionPropagatesWhenValidatorRejectsTree() throws Exception {
        doAnswer(invocation -> {
            throw new AstValidationException("Invalid AST block type: bad");
        }).when(astValidator).validateContent(anyString());

        JsonNode badBlock = objectMapper.readTree("""
                {
                  "id": "b-bad",
                  "type": "bad",
                  "children": []
                }
                """);
        AddBlockRequest request = new AddBlockRequest("root", badBlock, 0L);

        assertThrows(
                AstValidationException.class,
                () -> docBlockService.addBlock(DOC_ID, request, null)
        );
        verify(documentRepository, never()).saveAndFlush(any());
    }

    private List<String> extractIds(JsonNode arrayNode) {
        List<String> ids = new ArrayList<>();
        if (arrayNode != null && arrayNode.isArray()) {
            for (JsonNode item : arrayNode) {
                if (item.has("id") && !item.get("id").isNull()) {
                    ids.add(item.get("id").asString());
                }
            }
        }
        return ids;
    }
}
