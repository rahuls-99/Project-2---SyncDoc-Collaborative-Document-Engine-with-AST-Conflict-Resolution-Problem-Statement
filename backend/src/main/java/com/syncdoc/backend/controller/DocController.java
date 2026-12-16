package com.syncdoc.backend.controller;

import com.syncdoc.backend.dto.DocDetailResponse;
import com.syncdoc.backend.dto.DocSummaryResponse;
import com.syncdoc.backend.service.DocQueryService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/docs")
public class DocController {

    private final DocQueryService docQueryService;

    public DocController(DocQueryService docQueryService) {
        this.docQueryService = docQueryService;
    }

    public record CreateDocRequest(String title, String content) {
    }

    @PostMapping
    public ResponseEntity<DocDetailResponse> createDoc(@RequestBody CreateDocRequest request) {
        DocDetailResponse created = docQueryService.createDoc(request.title(), request.content());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public ResponseEntity<List<DocSummaryResponse>> getAllDocs() {
        return ResponseEntity.ok(docQueryService.listDocs());
    }

    @GetMapping("/{id}")
    public ResponseEntity<DocDetailResponse> getDocById(@PathVariable("id") String docId) {
        return ResponseEntity.ok(docQueryService.getDocById(docId));
    }
}
