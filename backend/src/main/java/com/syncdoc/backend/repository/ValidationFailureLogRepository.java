package com.syncdoc.backend.repository;
import com.syncdoc.backend.entity.ValidationFailureLog;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ValidationFailureLogRepository extends JpaRepository<ValidationFailureLog, Long> {
}
