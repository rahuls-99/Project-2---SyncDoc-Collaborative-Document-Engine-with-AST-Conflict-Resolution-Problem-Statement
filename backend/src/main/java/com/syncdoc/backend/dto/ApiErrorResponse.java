package com.syncdoc.backend.dto;
import java.time.Instant;
import java.util.List;
import java.util.Map;
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String code,
        String message,
        String path,
        Map<String, String> fieldErrors,
        List<String> astErrors
) {
    public static ApiErrorResponse of(
            int status,
            String error,
            String code,
            String message,
            String path,
            Map<String, String> fieldErrors,
            List<String> astErrors
    ) {
        return new ApiErrorResponse(
                Instant.now(),
                status,
                error,
                code,
                message,
                path,
                fieldErrors,
                astErrors
        );
    }
}
