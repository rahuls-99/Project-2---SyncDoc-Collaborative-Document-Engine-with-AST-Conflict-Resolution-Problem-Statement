package com.syncdoc.backend.service;
import com.syncdoc.backend.entity.ValidationFailureLog;
import com.syncdoc.backend.repository.ValidationFailureLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
@Service
public class ValidationAuditService {
    private final ValidationFailureLogRepository repository;
    public ValidationAuditService(ValidationFailureLogRepository repository) {
        this.repository = repository;
    }
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(
            String documentId,
            String blockId,
            String errorCode,
            int httpStatus,
            String requestPath,
            String sanitizedMessage
    ) {
        ValidationFailureLog entry = new ValidationFailureLog();
        entry.setDocumentId(trimToNull(documentId, 128));
        entry.setBlockId(trimToNull(blockId, 128));
        entry.setErrorCode(errorCode);
        entry.setHttpStatus(httpStatus);
        entry.setRequestPath(trimToNull(requestPath, 255));
        entry.setSanitizedMessage(trimToNull(sanitizedMessage, 512));
        repository.save(entry);
    }
    private String trimToNull(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }
}
