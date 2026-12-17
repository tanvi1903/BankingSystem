package com.banking.bankingsystem.controller;

import com.banking.bankingsystem.dto.request.TransactionRequest;
import com.banking.bankingsystem.dto.response.TransactionResponse;
import com.banking.bankingsystem.entity.Account;
import com.banking.bankingsystem.entity.Transaction;
import com.banking.bankingsystem.enums.ChannelType;
import com.banking.bankingsystem.enums.TransactionType;
import com.banking.bankingsystem.repository.AccountRepository;
import com.banking.bankingsystem.repository.TransactionRepository;
import com.banking.bankingsystem.security.CustomerUserDetails;
import com.banking.bankingsystem.service.TransactionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Exposes REST endpoints for deposits, withdrawals, transfers, and paginated transaction ledgers
 * with ownership enforcement for customers and platform-wide visibility for admins.
 */
@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
public class TransactionController {

    private final TransactionService transactionService;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;

    private CustomerUserDetails requireUser(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof CustomerUserDetails user)) {
            throw new AccessDeniedException("Authentication required.");
        }
        return user;
    }

    private boolean isAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    /**
     * Prevents horizontal privilege escalation: customers may only debit from their own
     * accounts (withdrawal/transfer) or credit into their own accounts (deposit).
     * Admins may transact across any account, including simulator/test accounts.
     */
    private void enforceCustomerOwnershipForTx(TransactionRequest request, Authentication auth) {
        if (isAdmin(auth)) return;
        CustomerUserDetails user = requireUser(auth);

        // Disallow non-admin callers from tagging production traffic as synthetic SIMULATOR traffic
        if (request.getChannel() == ChannelType.SIMULATOR) {
            request.setChannel(ChannelType.WEB);
        }

        Set<String> ownedAccounts = accountRepository.findNonTestByCustomerId(user.getCustomerId())
                .stream()
                .map(Account::getAccountId)
                .collect(Collectors.toSet());

        if (request.getType() == TransactionType.WITHDRAWAL || request.getType() == TransactionType.TRANSFER) {
            String srcId = request.getSourceAccountId() != null ? request.getSourceAccountId().trim() : null;
            if (srcId == null || ownedAccounts.stream().noneMatch(id -> id.equalsIgnoreCase(srcId))) {
                throw new AccessDeniedException("Access denied: you can only transact from your own accounts.");
            }
            request.setSourceAccountId(srcId);
        }
        if (request.getType() == TransactionType.DEPOSIT) {
            String destId = request.getDestinationAccountId() != null ? request.getDestinationAccountId().trim() : null;
            if (destId == null || ownedAccounts.stream().noneMatch(id -> id.equalsIgnoreCase(destId))) {
                throw new AccessDeniedException("Access denied: you can only deposit into your own accounts.");
            }
            request.setDestinationAccountId(destId);
        }
    }

    /**
     * Unified entry point supporting DEPOSIT, WITHDRAWAL, and TRANSFER payloads.
     */
    @PostMapping("/process")
    public ResponseEntity<TransactionResponse> processTransaction(
            @Valid @RequestBody TransactionRequest request, Authentication auth) {
        enforceCustomerOwnershipForTx(request, auth);
        TransactionResponse response = transactionService.processTransaction(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Deposits funds into a customer-owned active account via {@code @Transactional} service execution.
     */
    @PostMapping("/deposit")
    public ResponseEntity<TransactionResponse> deposit(
            @Valid @RequestBody TransactionRequest request, Authentication auth) {
        request.setType(TransactionType.DEPOSIT);
        enforceCustomerOwnershipForTx(request, auth);
        TransactionResponse response = transactionService.deposit(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Withdraws funds from a customer-owned active account under pessimistic row locking.
     */
    @PostMapping("/withdraw")
    public ResponseEntity<TransactionResponse> withdraw(
            @Valid @RequestBody TransactionRequest request, Authentication auth) {
        request.setType(TransactionType.WITHDRAWAL);
        enforceCustomerOwnershipForTx(request, auth);
        TransactionResponse response = transactionService.withdraw(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Executes an atomic inter-account transfer with ordered locks to avoid deadlocks.
     */
    @PostMapping("/transfer")
    public ResponseEntity<TransactionResponse> transfer(
            @Valid @RequestBody TransactionRequest request, Authentication auth) {
        request.setType(TransactionType.TRANSFER);
        enforceCustomerOwnershipForTx(request, auth);
        TransactionResponse response = transactionService.transfer(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/account/{accountId}")
    public ResponseEntity<List<Transaction>> getAccountHistory(@PathVariable String accountId, Authentication auth) {
        if (!isAdmin(auth)) {
            CustomerUserDetails user = requireUser(auth);
            Account account = accountRepository.findById(accountId).orElse(null);
            if (account == null || !user.getCustomerId().equalsIgnoreCase(account.getCustomer().getCustomerId())) {
                throw new AccessDeniedException("Access denied: you can only view transactions for your own accounts.");
            }
        }
        return ResponseEntity.ok(transactionService.getAccountHistory(accountId));
    }

    @GetMapping
    public ResponseEntity<List<Transaction>> getAllTransactions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size,
            @RequestParam(defaultValue = "false") boolean includeTest,
            Authentication auth) {
        if (isAdmin(auth)) {
            Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(200, Math.max(1, size)));
            Page<Transaction> txPage = includeTest
                    ? transactionRepository.findAllByOrderByCreatedAtDesc(pageable)
                    : transactionRepository.findAllNonTest(pageable);
            return ResponseEntity.ok(txPage.getContent());
        }

        CustomerUserDetails user = requireUser(auth);
        List<String> ownedIds = accountRepository.findNonTestByCustomerId(user.getCustomerId())
                .stream()
                .map(Account::getAccountId)
                .toList();
        if (ownedIds.isEmpty()) {
            return ResponseEntity.ok(Collections.emptyList());
        }
        return ResponseEntity.ok(transactionRepository.findByCustomerAccountIds(ownedIds));
    }

    /**
     * Returns paginated transaction history scoped by role (Admin sees global ledger; Customer sees own accounts).
     */
    @GetMapping("/paged")
    public ResponseEntity<Map<String, Object>> getTransactionsPaged(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "false") boolean includeTest,
            Authentication auth) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)));
        Page<Transaction> txPage;

        if (isAdmin(auth)) {
            txPage = includeTest
                    ? transactionRepository.findAllByOrderByCreatedAtDesc(pageable)
                    : transactionRepository.findAllNonTest(pageable);
        } else {
            CustomerUserDetails user = requireUser(auth);
            List<String> ownedIds = accountRepository.findNonTestByCustomerId(user.getCustomerId())
                    .stream()
                    .map(Account::getAccountId)
                    .toList();
            if (ownedIds.isEmpty()) {
                txPage = Page.empty(pageable);
            } else {
                txPage = transactionRepository.findByCustomerAccountIds(ownedIds, pageable);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", txPage.getContent());
        result.put("page", txPage.getNumber());
        result.put("size", txPage.getSize());
        result.put("totalElements", txPage.getTotalElements());
        result.put("totalPages", txPage.getTotalPages());
        return ResponseEntity.ok(result);
    }
}
