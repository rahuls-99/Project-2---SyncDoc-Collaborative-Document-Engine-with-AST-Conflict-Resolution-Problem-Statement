package com.syncdoc.backend.exception;

import org.springframework.http.HttpStatus;

public class PdfExportException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public PdfExportException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public PdfExportException(HttpStatus status, String code, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
