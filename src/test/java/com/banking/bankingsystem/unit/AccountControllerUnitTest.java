package com.banking.bankingsystem.unit;

import com.banking.bankingsystem.controller.AccountController;
import com.banking.bankingsystem.dto.response.AccountResponse;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.enums.UserRole;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.security.CustomerUserDetails;
import com.banking.bankingsystem.service.AccountRequestService;
import com.banking.bankingsystem.service.AccountService;
import com.banking.bankingsystem.service.AdminAuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountControllerUnitTest {

    @Mock private AccountService accountService;
    @Mock private AccountRequestService accountRequestService;
    @Mock private AccountRepository accountRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AdminAuditService adminAuditService;

    private AccountController accountController;
    private Authentication adminAuth;
    private Authentication custAuth;

    @BeforeEach
    void setUp() {
        accountController = new AccountController(
                accountService, accountRequestService, accountRepository,
                customerRepository, passwordEncoder, adminAuditService);

        CustomerUserDetails adminDetails = new CustomerUserDetails(Customer.builder()
                .customerId("CUST000").fullName("Admin").email("admin@bankingsystem.com")
                .passwordHash("hash").role(UserRole.ADMIN).status(CustomerStatus.ACTIVE).build());
        adminAuth = new UsernamePasswordAuthenticationToken(adminDetails, null, adminDetails.getAuthorities());

        CustomerUserDetails custDetails = new CustomerUserDetails(Customer.builder()
                .customerId("CUST001").fullName("Tanvi").email("tanvi@bankingsystem.com")
                .passwordHash("hash").role(UserRole.CUSTOMER).status(CustomerStatus.ACTIVE).build());
        custAuth = new UsernamePasswordAuthenticationToken(custDetails, null, custDetails.getAuthorities());
    }

    @Test
    void updateAccountStatusFreezesAndFlushesAccount() {
        Account acc = Account.builder()
                .accountId("ACC1001")
                .status(AccountStatus.ACTIVE)
                .balance(new BigDecimal("10000.00"))
                .build();
        AccountResponse frozenDto = AccountResponse.builder()
                .accountId("ACC1001").status(AccountStatus.FROZEN).build();

        when(accountRepository.findByIdForUpdate("ACC1001")).thenReturn(Optional.of(acc));
        when(accountRepository.saveAndFlush(acc)).thenReturn(acc);
        when(accountService.getAccountById("ACC1001")).thenReturn(frozenDto);

        ResponseEntity<?> response = accountController.updateAccountStatus(
                " ACC1001 ", Map.of("status", "FROZEN"), null, adminAuth);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(AccountStatus.FROZEN, acc.getStatus());
        verify(accountRepository).saveAndFlush(acc);
        verify(adminAuditService).log(eq("ACCOUNT"), eq("ACC1001"), eq("STATUS_FROZEN"), eq(adminAuth), isNull(), anyString());
    }

    @Test
    void customerCannotViewAnotherCustomersAccount() {
        AccountResponse other = AccountResponse.builder()
                .accountId("ACC2004").customerId("CUST002").status(AccountStatus.ACTIVE).build();
        when(accountService.getAccountById("ACC2004")).thenReturn(other);

        ResponseEntity<?> res = accountController.getAccountById("ACC2004", custAuth);
        assertEquals(HttpStatus.FORBIDDEN, res.getStatusCode());
    }

    @Test
    void transferDirectoryExcludesFrozenAccounts() {
        AccountResponse active = AccountResponse.builder()
                .accountId("ACC1001").customerId("CUST001").customerName("Tanvi")
                .accountType(AccountType.SAVINGS).status(AccountStatus.ACTIVE).build();
        AccountResponse frozen = AccountResponse.builder()
                .accountId("ACC4001").customerId("CUST004").customerName("Rohan")
                .accountType(AccountType.SAVINGS).status(AccountStatus.FROZEN).build();
        when(accountService.getAllAccounts()).thenReturn(List.of(active, frozen));

        ResponseEntity<List<Map<String, String>>> res = accountController.getTransferDirectory();
        assertEquals(1, res.getBody().size());
        assertEquals("ACC1001", res.getBody().get(0).get("accountId"));
    }
}
