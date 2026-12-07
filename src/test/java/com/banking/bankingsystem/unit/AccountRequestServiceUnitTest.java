package com.banking.bankingsystem.unit;

import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.AccountRequest;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.AccountRequestStatus;
import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.enums.CustomerStatus;
import com.banking.bankingsystem.exception.InvalidTransactionException;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.AccountRequestRepository;
import com.banking.bankingsystem.repository.CustomerRepository;
import com.banking.bankingsystem.service.AccountRequestService;
import com.banking.bankingsystem.service.AdminAuditService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountRequestServiceUnitTest {

    @Mock private AccountRequestRepository accountRequestRepository;
    @Mock private AccountRepository accountRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private AdminAuditService adminAuditService;

    @InjectMocks
    private AccountRequestService accountRequestService;

    @Test
    void submitRequestRejectsSuspendedCustomerOrNegativeDeposit() {
        Customer suspended = Customer.builder()
                .customerId("CUST-S")
                .status(CustomerStatus.SUSPENDED)
                .build();
        when(customerRepository.findById("CUST-S")).thenReturn(Optional.of(suspended));

        assertThrows(InvalidTransactionException.class, () ->
                accountRequestService.submitRequest("CUST-S", AccountType.SAVINGS, BigDecimal.TEN, "Test", null));

        Customer active = Customer.builder().customerId("CUST-A").status(CustomerStatus.ACTIVE).build();
        when(customerRepository.findById("CUST-A")).thenReturn(Optional.of(active));

        assertThrows(InvalidTransactionException.class, () ->
                accountRequestService.submitRequest("CUST-A", AccountType.SAVINGS, new BigDecimal("-1"), "Test", null));
    }

    @Test
    void approveRequestCreatesAccountAndVerifiesPendingCustomer() {
        Customer pendingCust = Customer.builder()
                .customerId("CUST-P")
                .fullName("Rohan")
                .email("rohan@bank.test")
                .phone("9876500001")
                .status(CustomerStatus.PENDING)
                .kycStatus("PENDING")
                .build();
        AccountRequest req = AccountRequest.builder()
                .requestId("REQ-1001")
                .customer(pendingCust)
                .accountType(AccountType.SAVINGS)
                .initialDeposit(new BigDecimal("5000.00"))
                .status(AccountRequestStatus.PENDING)
                .build();

        when(accountRequestRepository.findById("REQ-1001")).thenReturn(Optional.of(req));
        when(accountRepository.existsById(anyString())).thenReturn(false);
        when(accountRepository.save(any(Account.class))).thenAnswer(inv -> inv.getArgument(0));
        when(accountRequestRepository.save(any(AccountRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> result = accountRequestService.approveRequest("REQ-1001", "CUST000", null);

        assertEquals("APPROVED", result.get("status"));
        assertNotNull(result.get("assignedAccountId"));
        assertEquals(CustomerStatus.ACTIVE, pendingCust.getStatus());
        assertEquals("VERIFIED", pendingCust.getKycStatus());
        verify(customerRepository).save(pendingCust);
        verify(accountRepository).save(any(Account.class));
    }

    @Test
    void rejectRequestUpdatesStatusAndReason() {
        Customer cust = Customer.builder().customerId("CUST-1").fullName("Aarav").status(CustomerStatus.ACTIVE).build();
        AccountRequest req = AccountRequest.builder()
                .requestId("REQ-2001")
                .customer(cust)
                .accountType(AccountType.CORPORATE)
                .initialDeposit(BigDecimal.ZERO)
                .status(AccountRequestStatus.PENDING)
                .build();

        when(accountRequestRepository.findById("REQ-2001")).thenReturn(Optional.of(req));
        when(accountRequestRepository.save(any(AccountRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> res = accountRequestService.rejectRequest("REQ-2001", "Missing KYC docs", "CUST000", null);

        assertEquals("REJECTED", res.get("status"));
        assertEquals("Missing KYC docs", res.get("rejectionReason"));
    }
}
