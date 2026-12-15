package com.syncdoc.backend.service;

import com.syncdoc.backend.dto.AuthResponse;
import com.syncdoc.backend.dto.LoginRequest;
import com.syncdoc.backend.dto.RegisterRequest;
import com.syncdoc.backend.dto.UserResponse;
import com.syncdoc.backend.entity.User;
import com.syncdoc.backend.repository.UserRepository;
import com.syncdoc.backend.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public UserResponse register(RegisterRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase();

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email is already registered");
        }

        User user = new User();
        user.setUserId(generateUniqueUserId());
        user.setFullName(request.getFullName().trim());
        user.setEmail(normalizedEmail);
        user.setPassword(passwordEncoder.encode(request.getPassword()));

        User saved = userRepository.save(user);

        return new UserResponse(
                saved.getId(),
                saved.getUserId(),
                saved.getFullName(),
                saved.getEmail(),
                saved.getCreatedAt()
        );
    }

    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase();

        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }

        String token = jwtService.generateToken(user);

        return new AuthResponse(
                token,
                user.getId(),
                user.getUserId(),
                user.getFullName(),
                user.getEmail()
        );
    }

    public UserResponse getCurrentUser(String email) {
        String normalizedEmail = email.trim().toLowerCase();
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        return new UserResponse(
                user.getId(),
                user.getUserId(),
                user.getFullName(),
                user.getEmail(),
                user.getCreatedAt()
        );
    }

    private String generateUniqueUserId() {
        String candidate;
        do {
            String shortCode = UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
            candidate = "USR-" + shortCode;
        } while (userRepository.existsByUserId(candidate));
        return candidate;
    }
}