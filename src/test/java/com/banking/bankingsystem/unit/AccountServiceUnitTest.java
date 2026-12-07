package com.banking.bankingsystem.unit;

import com.banking.bankingsystem.dto.response.AccountResponse;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Customer;
import com.banking.bankingsystem.enums.AccountStatus;
import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.exception.AccountNotFoundException;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.service.AccountService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceUnitTest {

    @Mock
    private AccountRepository accountRepository;

    @InjectMocks
    private AccountService accountService;

    @Test
    void getAccountByIdMapsFieldsCorrectly() {
        Customer customer = Customer.builder()
                .customerId("CUST001")
                .fullName("Tanvi Juneja")
                .email("tanvi@bankingsystem.com")
                .build();
        Account account = Account.builder()
                .accountId("ACC1001")
                .customer(customer)
                .accountType(AccountType.SAVINGS)
                .balance(new BigDecimal("15000.00"))
                .status(AccountStatus.ACTIVE)
                .build();
        when(accountRepository.findById("ACC1001")).thenReturn(Optional.of(account));

        AccountResponse res = accountService.getAccountById("ACC1001");

        assertEquals("ACC1001", res.getAccountId());
        assertEquals("CUST001", res.getCustomerId());
        assertEquals("Tanvi Juneja", res.getCustomerName());
        assertEquals(AccountStatus.ACTIVE, res.getStatus());
        assertEquals(0, new BigDecimal("15000.00").compareTo(res.getBalance()));
    }

    @Test
    void getAccountByIdThrowsWhenNotFound() {
        when(accountRepository.findById("UNKNOWN")).thenReturn(Optional.empty());
        assertThrows(AccountNotFoundException.class, () -> accountService.getAccountById("UNKNOWN"));
    }

    @Test
    void getAllAndCustomerAccountsReturnNonTestLists() {
        Customer c = Customer.builder().customerId("CUST002").fullName("Aarav").email("aarav@bank.test").build();
        Account a = Account.builder().accountId("ACC2004").customer(c).accountType(AccountType.CURRENT)
                .balance(new BigDecimal("25000.00")).status(AccountStatus.FROZEN).build();

        when(accountRepository.findAllNonTestAccounts()).thenReturn(List.of(a));
        when(accountRepository.findNonTestByCustomerId("CUST002")).thenReturn(List.of(a));

        assertEquals(1, accountService.getAllAccounts().size());
        assertEquals(AccountStatus.FROZEN, accountService.getAccountsByCustomerId("CUST002").get(0).getStatus());
    }
}
