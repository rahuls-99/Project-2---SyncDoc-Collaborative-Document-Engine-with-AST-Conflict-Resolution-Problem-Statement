package com.syncdoc.backend.validation;

import com.syncdoc.backend.model.Document;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

public class AstValidationListener {

    private static final AstValidator AST_VALIDATOR = new AstValidator();

    @PrePersist
    public void beforePersist(Document document) {
        if (document != null) {
            AST_VALIDATOR.validateContent(document.getContent());
        }
    }

    @PreUpdate
    public void beforeUpdate(Document document) {
        if (document != null) {
            AST_VALIDATOR.validateContent(document.getContent());
        }
    }
}
