package com.syncdoc.backend.compiler;

public class AstValidationException extends RuntimeException {

    public AstValidationException(String message, Throwable cause) {
        super(message, cause);
    }

    public AstValidationException(String message) {
        super(message);
    }
}
