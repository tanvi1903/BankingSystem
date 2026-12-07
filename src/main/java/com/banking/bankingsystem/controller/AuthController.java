package com.banking.bankingsystem.controller;

import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.security.CustomerUserDetails;
import com.banking.bankingsystem.security.JwtService;
import com.banking.bankingsystem.service.AdminAuditService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AdminAuditService adminAuditService;

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest req) {
        String email = req.getEmail().trim().toLowerCase();
        Customer customer = customerRepository.findByEmailIgnoreCase(email).orElse(null);
        if (customer == null || customer.isTest() || !matchesPassword(customer, req.getPassword())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("errorCode", "INVALID_CREDENTIALS", "message", "Invalid email or password."));
        }

        if (customer.getStatus() == CustomerStatus.REJECTED) {
            String reason = customer.getRejectionReason() != null ? " Reason: " + customer.getRejectionReason() : "";
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("errorCode", "CUSTOMER_REJECTED", "message", "Your registration was rejected by an administrator." + reason));
        }

        if (customer.getStatus() == CustomerStatus.SUSPENDED) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("errorCode", "CUSTOMER_SUSPENDED", "message", "Your account has been suspended. Please contact support."));
        }

        CustomerUserDetails userDetails = new CustomerUserDetails(customer);
        String token = jwtService.generateToken(userDetails);

        adminAuditService.logWithActor(
                "AUTH", customer.getCustomerId(), "LOGIN",
                customer.getCustomerId(), customer.getEmail(), null,
                "User authenticated with role " + customer.getRole().name()
        );

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("token", token);
        response.put("user", toUserMap(customer));
        return ResponseEntity.ok(response);
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@Valid @RequestBody RegisterRequest req) {
        String email = req.getEmail().trim().toLowerCase();
        String phone = req.getPhone().trim();
        String fullName = req.getFullName().trim();

        if (customerRepository.existsByEmailIgnoreCase(email)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("errorCode", "EMAIL_EXISTS", "message", "An account with this email already exists."));
        }
        if (customerRepository.existsByPhone(phone)) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("errorCode", "PHONE_EXISTS", "message", "An account with this phone number already exists."));
        }

        String customerId = generateCustomerId();
        Customer customer = Customer.builder()
                .customerId(customerId)
                .fullName(fullName)
                .email(email)
                .phone(phone)
                .passwordHash(passwordEncoder.encode(req.getPassword()))
                .role(UserRole.CUSTOMER)
                .status(CustomerStatus.PENDING)
                .kycStatus("PENDING")
                .isTest(false)
                .build();

        Customer saved = customerRepository.save(customer);

        adminAuditService.logWithActor(
                "CUSTOMER", saved.getCustomerId(), "REGISTERED",
                saved.getCustomerId(), saved.getEmail(), null,
                "New customer registered with status PENDING"
        );

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("message", "Registration successful. Your profile is pending administrator review.");
        response.put("user", toUserMap(saved));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/me")
    public ResponseEntity<?> currentUser(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof CustomerUserDetails details)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Not authenticated"));
        }
        Customer customer = customerRepository.findById(details.getCustomerId()).orElse(null);
        if (customer == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "User not found"));
        }
        return ResponseEntity.ok(toUserMap(customer));
    }

    private boolean matchesPassword(Customer customer, String rawPassword) {
        String stored = customer.getPasswordHash();
        if (stored == null || rawPassword == null) {
            return false;
        }
        if (stored.startsWith("$2a$") || stored.startsWith("$2b$") || stored.startsWith("$2y$")) {
            return passwordEncoder.matches(rawPassword, stored);
        }
        if (stored.equals(rawPassword)) {
            customer.setPasswordHash(passwordEncoder.encode(rawPassword));
            customerRepository.save(customer);
            return true;
        }
        return false;
    }

    private String generateCustomerId() {
        String id;
        do {
            id = "CUST" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
        } while (customerRepository.existsById(id));
        return id;
    }

    private Map<String, Object> toUserMap(Customer c) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("customerId", c.getCustomerId());
        user.put("fullName", c.getFullName());
        user.put("email", c.getEmail());
        user.put("phone", c.getPhone());
        user.put("role", c.getRole().name());
        user.put("status", c.getStatus().name());
        user.put("kycStatus", c.getKycStatus());
        user.put("rejectionReason", c.getRejectionReason());
        user.put("createdAt", c.getCreatedAt());
        return user;
    }

    @Data
    public static class LoginRequest {
        @NotBlank(message = "Email is required")
        @Email(message = "Please enter a valid email address")
        private String email;

        @NotBlank(message = "Password is required")
        private String password;
    }

    @Data
    public static class RegisterRequest {
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 100, message = "Full name must be between 2 and 100 characters")
        private String fullName;

        @NotBlank(message = "Email is required")
        @Email(message = "Please enter a valid email address")
        private String email;

        @NotBlank(message = "Phone number is required")
        @Size(min = 7, max = 20, message = "Phone number must be between 7 and 20 characters")
        private String phone;

        @NotBlank(message = "Password is required")
        @Size(min = 6, max = 100, message = "Password must be at least 6 characters")
        private String password;
    }
}
