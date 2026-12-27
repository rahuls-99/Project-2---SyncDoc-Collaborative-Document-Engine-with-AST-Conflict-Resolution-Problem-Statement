package com.syncdoc.backend.compiler;

public record AstCompileResult(
        String docId,
        long revision,
        String html,
        String etag
) {
}
