package com.syncdoc.backend.controller;

import com.syncdoc.backend.dto.RestoreVersionResponse;
import com.syncdoc.backend.dto.VersionSummaryResponse;
import com.syncdoc.backend.service.DocVersionService;
import java.security.Principal;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/docs/{id}")
public class DocVersionController {

    private final DocVersionService docVersionService;

    public DocVersionController(DocVersionService docVersionService) {
        this.docVersionService = docVersionService;
    }

    @GetMapping("/versions")
    public ResponseEntity<Page<VersionSummaryResponse>> listVersions(
            @PathVariable("id") String docId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Principal principal
    ) {
        String actor = principal != null ? principal.getName() : "anonymous";
        return ResponseEntity.ok(docVersionService.listVersions(docId, actor, page, size));
    }

    @PostMapping("/restore/{vId}")
    public ResponseEntity<RestoreVersionResponse> restoreVersion(
            @PathVariable("id") String docId,
            @PathVariable("vId") String versionId,
            Principal principal
    ) {
        String actor = principal != null ? principal.getName() : "anonymous";
        return ResponseEntity.ok(docVersionService.restoreVersion(docId, versionId, actor));
    }
}
