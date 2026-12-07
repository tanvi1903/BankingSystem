package com.banking.bankingsystem.controller;

import com.banking.bankingsystem.enums.AccountType;
import com.banking.bankingsystem.security.CustomerUserDetails;
import com.banking.bankingsystem.service.AccountRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/account-requests")
@RequiredArgsConstructor
public class AccountRequestController {

    private final AccountRequestService accountRequestService;

    private CustomerUserDetails requireUser(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof CustomerUserDetails user)) {
            throw new AccessDeniedException("Authentication required.");
        }
        return user;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> createRequest(@RequestBody Map<String, Object> body, Authentication auth) {
        CustomerUserDetails user = requireUser(auth);

        // Customers can only request accounts for their own authenticated customerId
        String targetCustomerId = user.getCustomerId();
        if ("ADMIN".equals(user.getRole().name()) && body.get("customerId") != null && !body.get("customerId").toString().isBlank()) {
            targetCustomerId = body.get("customerId").toString().trim().toUpperCase();
        }

        AccountType type = AccountType.SAVINGS;
        if (body.get("accountType") != null) {
            type = AccountType.valueOf(body.get("accountType").toString().trim().toUpperCase());
        }

        BigDecimal initialDeposit = BigDecimal.ZERO;
        if (body.get("initialDeposit") != null && !body.get("initialDeposit").toString().isBlank()) {
            initialDeposit = new BigDecimal(body.get("initialDeposit").toString().trim());
        } else if (body.get("balance") != null && !body.get("balance").toString().isBlank()) {
            initialDeposit = new BigDecimal(body.get("balance").toString().trim());
        }

        String purpose = body.get("purpose") != null ? body.get("purpose").toString() : "Personal Banking";
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(accountRequestService.submitRequest(targetCustomerId, type, initialDeposit, purpose, auth));
    }

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> listRequests(
            @RequestParam(required = false) String status,
            Authentication auth) {
        CustomerUserDetails user = requireUser(auth);
        if ("ADMIN".equals(user.getRole().name())) {
            return ResponseEntity.ok(accountRequestService.getAllRequests(status));
        }
        return ResponseEntity.ok(accountRequestService.getRequestsForCustomer(user.getCustomerId()));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @RequestMapping(value = "/{requestId}/approve", method = {RequestMethod.POST, RequestMethod.PATCH, RequestMethod.PUT})
    public ResponseEntity<Map<String, Object>> approve(@PathVariable String requestId, Authentication auth) {
        CustomerUserDetails admin = requireUser(auth);
        return ResponseEntity.ok(accountRequestService.approveRequest(requestId, admin.getCustomerId(), auth));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @RequestMapping(value = "/{requestId}/reject", method = {RequestMethod.POST, RequestMethod.PATCH, RequestMethod.PUT})
    public ResponseEntity<Map<String, Object>> reject(
            @PathVariable String requestId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth) {
        CustomerUserDetails admin = requireUser(auth);
        String reason = body != null ? body.get("reason") : null;
        return ResponseEntity.ok(accountRequestService.rejectRequest(requestId, reason, admin.getCustomerId(), auth));
    }
}
