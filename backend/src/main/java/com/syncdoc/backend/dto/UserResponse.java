package com.syncdoc.backend.dto;

import java.time.LocalDateTime;

public class UserResponse {

    private Long id;
    private String userId;
    private String fullName;
    private String email;
    private LocalDateTime createdAt;

    public UserResponse(Long id, String userId, String fullName, String email, LocalDateTime createdAt) {
        this.id = id;
        this.userId = userId;
        this.fullName = fullName;
        this.email = email;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getFullName() {
        return fullName;
    }

    public String getEmail() {
        return email;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}