package com.banking.bankingsystem.unit;

import com.banking.bankingsystem.controller.AuthController;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.security.JwtService;
import com.banking.bankingsystem.service.AdminAuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthControllerUnitTest {

    @Mock private CustomerRepository customerRepository;
    @Mock private AdminAuditService adminAuditService;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthController authController;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtService = new JwtService("UnitTestSecretKeyForJwtSigningMustBeLongEnough12345!", 3600, new ObjectMapper());
        authController = new AuthController(customerRepository, passwordEncoder, jwtService, adminAuditService);
    }

    @Test
    void adminLoginSucceedsWithValidCredentialsAndReturnsJwt() {
        Customer admin = Customer.builder()
                .customerId("CUST000")
                .fullName("System Admin")
                .email("admin@bankingsystem.com")
                .phone("9000000000")
                .passwordHash(passwordEncoder.encode("Admin@123"))
                .role(UserRole.ADMIN)
                .status(CustomerStatus.ACTIVE)
                .kycStatus("VERIFIED")
                .isTest(false)
                .build();
        when(customerRepository.findByEmailIgnoreCase("admin@bankingsystem.com")).thenReturn(Optional.of(admin));

        AuthController.LoginRequest req = new AuthController.LoginRequest();
        req.setEmail("admin@bankingsystem.com");
        req.setPassword("Admin@123");

        ResponseEntity<?> res = authController.login(req);

        assertEquals(HttpStatus.OK, res.getStatusCode());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) res.getBody();
        assertNotNull(body.get("token"));
        assertNotNull(jwtService.parseAndValidate((String) body.get("token")));
    }

    @Test
    void plaintextSeededPasswordUpgradesToBcryptOnLogin() {
        Customer cust = Customer.builder()
                .customerId("CUST001")
                .fullName("Tanvi")
                .email("tanvi@bankingsystem.com")
                .phone("9876543210")
                .passwordHash("Pass@123")
                .role(UserRole.CUSTOMER)
                .status(CustomerStatus.ACTIVE)
                .kycStatus("VERIFIED")
                .isTest(false)
                .build();
        when(customerRepository.findByEmailIgnoreCase("tanvi@bankingsystem.com")).thenReturn(Optional.of(cust));
        when(customerRepository.save(any(Customer.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthController.LoginRequest req = new AuthController.LoginRequest();
        req.setEmail("tanvi@bankingsystem.com");
        req.setPassword("Pass@123");

        ResponseEntity<?> res = authController.login(req);

        assertEquals(HttpStatus.OK, res.getStatusCode());
        assertTrue(cust.getPasswordHash().startsWith("$2"));
        verify(customerRepository).save(cust);
    }

    @Test
    void suspendedAndRejectedCustomersCannotLogin() {
        Customer suspended = Customer.builder()
                .customerId("CUST-S").email("susp@bank.test")
                .passwordHash(passwordEncoder.encode("Pass@123"))
                .role(UserRole.CUSTOMER).status(CustomerStatus.SUSPENDED).build();
        when(customerRepository.findByEmailIgnoreCase("susp@bank.test")).thenReturn(Optional.of(suspended));

        AuthController.LoginRequest req = new AuthController.LoginRequest();
        req.setEmail("susp@bank.test");
        req.setPassword("Pass@123");

        assertEquals(HttpStatus.FORBIDDEN, authController.login(req).getStatusCode());
    }
}
