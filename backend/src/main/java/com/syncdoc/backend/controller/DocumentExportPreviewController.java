package com.syncdoc.backend.controller;

import com.syncdoc.backend.compiler.AstCompileResult;
import com.syncdoc.backend.compiler.AstToHtmlCompilerService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/documents")
public class DocumentExportPreviewController {

    private final AstToHtmlCompilerService compilerService;

    public DocumentExportPreviewController(AstToHtmlCompilerService compilerService) {
        this.compilerService = compilerService;
    }

    @GetMapping(value = "/{docId}/html", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> renderHtml(@PathVariable String docId) {
        long revision = 1L;
        String astJson = "{}";
        AstCompileResult result = compilerService.compile(docId, revision, astJson);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .eTag("\"" + result.etag() + "\"")
                .header("X-Content-Type-Options", "nosniff")
                .body(result.html());
    }
}
