package com.syncdoc.backend.controller;
import com.syncdoc.backend.dto.AddBlockRequest;
import com.syncdoc.backend.dto.BlockMutationResponse;
import com.syncdoc.backend.dto.DeleteBlockRequest;
import com.syncdoc.backend.dto.UpdateBlockRequest;
import com.syncdoc.backend.service.DocBlockService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/docs/{id}/blocks")
public class DocBlockController {
    private final DocBlockService docBlockService;
    public DocBlockController(DocBlockService docBlockService) {
        this.docBlockService = docBlockService;
    }
    @PostMapping
    public ResponseEntity<BlockMutationResponse> addBlock(
            @PathVariable("id") String docId,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @RequestBody AddBlockRequest request) {
        BlockMutationResponse response = docBlockService.addBlock(docId, request, parseVersionHeader(ifMatch));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
    @PatchMapping
    public ResponseEntity<BlockMutationResponse> updateBlock(
            @PathVariable("id") String docId,
            @RequestParam(value = "blockId", required = false) String blockId,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @RequestBody UpdateBlockRequest request) {
        BlockMutationResponse response = docBlockService.updateBlock(docId, blockId, request, parseVersionHeader(ifMatch));
        return ResponseEntity.ok(response);
    }
    @DeleteMapping
    public ResponseEntity<BlockMutationResponse> deleteBlock(
            @PathVariable("id") String docId,
            @RequestParam(value = "blockId", required = false) String blockId,
            @RequestHeader(value = "If-Match", required = false) String ifMatch,
            @RequestBody(required = false) DeleteBlockRequest request) {
        BlockMutationResponse response = docBlockService.deleteBlock(docId, blockId, request, parseVersionHeader(ifMatch));
        return ResponseEntity.ok(response);
    }
    private Long parseVersionHeader(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            return null;
        }
        String cleaned = ifMatch.trim().replace("\"", "").replace("W/", "");
        try {
            return Long.parseLong(cleaned);
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid If-Match version header: " + ifMatch);
        }
    }
}