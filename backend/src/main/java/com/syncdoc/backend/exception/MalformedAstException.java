package com.syncdoc.backend.exception;
import java.util.List;
public class MalformedAstException extends RuntimeException {
    private final List<String> violations;
    public MalformedAstException(String message, List<String> violations) {
        super(message);
        this.violations = violations;
    }
    public List<String> getViolations() {
        return violations;
    }
}
